#include "xwindow_swapchain.h"
#include "vulkan_helper.h"
#include "cpu_affinity.h"

/*
 * Gal4Android：多缓冲交换链。
 *
 * 上游的交换链只有一张图，直接别名到 X 窗口的 AHardwareBuffer 上：游戏（DXVK）在屏幕正在显示的缓冲区里
 * 画下一帧，present 时也不等 GPU 画完就通知 Java 刷新。结果是画到一半的帧会被显示出来（闪烁），
 * 而且 CPU 准备下一帧要等 GPU 画完上一帧，两边只能轮流干活。
 *
 * 现在：
 *   - 交换链有自己的 2~3 张普通 GPU 图，游戏在这里画；
 *   - 窗口有 4 份显示缓冲区（Java 的 GPUImage，见 VortekRendererComponent.getWindowBuffer）。present 时
 *     提交“等渲染完成 → 复制到一份没在显示的窗口缓冲区”的命令后立即返回；presenter 线程等复制完成后，
 *     再让 Java 在 renderLock 里把窗口纹理换成这一份（showWindowBuffer）。屏幕只会读到写完的缓冲区，
 *     正在写的那份既不是当前显示的，也不是刚换下来、GL 可能还在读的那份；
 *   - acquire 时先把最新的整帧复制回交给游戏的那张图：游戏可能只重画变化的部分（局部 Present），
 *     图里必须是上一帧的内容；
 *   - 窗口缓冲区一直保持 GENERAL 布局，不用 UNDEFINED（Mali 等分块 GPU 上会让旧内容失效）。
 *
 * 创建失败时退回上游的单缓冲做法（buffered = false）。
 */

#define MAX_SWAPCHAIN_IMAGES XWINDOW_SWAPCHAIN_MAX_IMAGES

void getWindowExtent(JMethods* jmethods, int windowId, VkExtent2D* extent) {
    if (jmethods->getWindowExtent) {
        jlong packed = (*jmethods->env)->CallLongMethod(jmethods->env, jmethods->obj, jmethods->getWindowExtent, windowId);
        extent->width = (uint32_t)((uint64_t)packed >> 32);
        extent->height = (uint32_t)(packed & 0xffffffffu);
        return;
    }
    extent->width = (*jmethods->env)->CallIntMethod(jmethods->env, jmethods->obj, jmethods->getWindowWidth, windowId);
    extent->height = (*jmethods->env)->CallIntMethod(jmethods->env, jmethods->obj, jmethods->getWindowHeight, windowId);
}

static jboolean useBGRA(XWindowSwapchain* swapchain) {
    return swapchain->imageFormat == VK_FORMAT_B8G8R8A8_UNORM || swapchain->imageFormat == VK_FORMAT_B8G8R8A8_SRGB;
}

static AHardwareBuffer* getWindowHardwareBuffer(XWindowSwapchain* swapchain) {
    JMethods* jmethods = swapchain->jmethods;
    jlong ptr = (*jmethods->env)->CallLongMethod(jmethods->env, jmethods->obj, jmethods->getWindowHardwareBuffer, swapchain->windowId, useBGRA(swapchain));
    return (AHardwareBuffer*)ptr;
}

static AHardwareBuffer* getWindowBuffer(XWindowSwapchain* swapchain, int index) {
    JMethods* jmethods = swapchain->jmethods;
    if (!jmethods->getWindowBuffer) return NULL;
    jlong ptr = (*jmethods->env)->CallLongMethod(jmethods->env, jmethods->obj, jmethods->getWindowBuffer, swapchain->windowId,
                                                 index, XWINDOW_SWAPCHAIN_WINDOW_BUFFERS, useBGRA(swapchain));
    return (AHardwareBuffer*)ptr;
}

static VkResult createImageMemory(VkDevice device, VkImage image, AHardwareBuffer* hardwareBuffer, VkDeviceMemory* pMemory) {
    VkAndroidHardwareBufferPropertiesANDROID ahbProperties = {0};
    ahbProperties.sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID;
    vulkanWrapper.vkGetAndroidHardwareBufferPropertiesANDROID(device, hardwareBuffer, &ahbProperties);

    VkImportAndroidHardwareBufferInfoANDROID memoryImportInfo = {0};
    memoryImportInfo.sType = VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID;
    memoryImportInfo.buffer = hardwareBuffer;

    VkMemoryDedicatedAllocateInfo memoryDedicatedInfo = {0};
    memoryDedicatedInfo.sType = VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO;
    memoryDedicatedInfo.pNext = &memoryImportInfo;
    memoryDedicatedInfo.image = image;
    memoryDedicatedInfo.buffer = VK_NULL_HANDLE;

    VkMemoryAllocateInfo memoryInfo = {0};
    memoryInfo.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    memoryInfo.pNext = &memoryDedicatedInfo;
    memoryInfo.allocationSize = ahbProperties.allocationSize;
    memoryInfo.memoryTypeIndex = getMemoryTypeIndex(ahbProperties.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);

    VkDeviceMemory memory;
    VkResult result = vulkanWrapper.vkAllocateMemory(device, &memoryInfo, NULL, &memory);
    if (result != VK_SUCCESS) return result;

    result = vulkanWrapper.vkBindImageMemory(device, image, memory, 0);
    if (result != VK_SUCCESS) {
        vulkanWrapper.vkFreeMemory(device, memory, NULL);
        return result;
    }

    *pMemory = memory;
    return VK_SUCCESS;
}

/** 把一个 AHardwareBuffer 包成 VkImage（窗口缓冲区）。 */
static VkResult importHardwareBuffer(VkDevice device, XWindowSwapchain* swapchain, AHardwareBuffer* hardwareBuffer, VkImageUsageFlags usage,
                                     VkImage* pImage, VkDeviceMemory* pMemory) {
    if (!hardwareBuffer) return VK_ERROR_INITIALIZATION_FAILED;

    AHardwareBuffer_Desc ahbDesc = {0};
    AHardwareBuffer_describe(hardwareBuffer, &ahbDesc);

    VkExternalFormatANDROID externalFormatAndroid = {0};
    externalFormatAndroid.sType = VK_STRUCTURE_TYPE_EXTERNAL_FORMAT_ANDROID;
    externalFormatAndroid.externalFormat = 0;

    VkExternalMemoryImageCreateInfo externalMemoryImageInfo = {0};
    externalMemoryImageInfo.sType = VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO;
    externalMemoryImageInfo.pNext = &externalFormatAndroid;
    externalMemoryImageInfo.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;

    VkImageCreateInfo imageInfo = {0};
    imageInfo.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
    imageInfo.pNext = &externalMemoryImageInfo;
    imageInfo.flags = VK_IMAGE_CREATE_ALIAS_BIT;
    imageInfo.imageType = VK_IMAGE_TYPE_2D;
    imageInfo.format = swapchain->imageFormat;
    imageInfo.extent.width = ahbDesc.width;
    imageInfo.extent.height = ahbDesc.height;
    imageInfo.extent.depth = 1;
    imageInfo.mipLevels = 1;
    imageInfo.arrayLayers = 1;
    imageInfo.samples = VK_SAMPLE_COUNT_1_BIT;
    imageInfo.tiling = VK_IMAGE_TILING_OPTIMAL;
    imageInfo.usage = usage;
    imageInfo.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    imageInfo.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;

    VkImage image;
    VkResult result = vulkanWrapper.vkCreateImage(device, &imageInfo, NULL, &image);
    if (result != VK_SUCCESS) return result;

    VkDeviceMemory memory;
    result = createImageMemory(device, image, hardwareBuffer, &memory);
    if (result != VK_SUCCESS) {
        vulkanWrapper.vkDestroyImage(device, image, NULL);
        return result;
    }

    *pImage = image;
    *pMemory = memory;
    return VK_SUCCESS;
}

/** 多缓冲用的普通 GPU 图，游戏在这里画，之后复制到窗口缓冲区。 */
static VkResult createOffscreenImage(VkDevice device, XWindowSwapchain* swapchain, XWindowSwapchain_Image* swapchainImage) {
    VkImageCreateInfo imageInfo = {0};
    imageInfo.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
    imageInfo.imageType = VK_IMAGE_TYPE_2D;
    imageInfo.format = swapchain->imageFormat;
    imageInfo.extent.width = swapchain->imageExtent.width;
    imageInfo.extent.height = swapchain->imageExtent.height;
    imageInfo.extent.depth = 1;
    imageInfo.mipLevels = 1;
    imageInfo.arrayLayers = 1;
    imageInfo.samples = VK_SAMPLE_COUNT_1_BIT;
    imageInfo.tiling = VK_IMAGE_TILING_OPTIMAL;
    imageInfo.usage = swapchain->imageUsage | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    imageInfo.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    imageInfo.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;

    VkResult result = vulkanWrapper.vkCreateImage(device, &imageInfo, NULL, &swapchainImage->image);
    if (result != VK_SUCCESS) return result;

    VkMemoryRequirements requirements;
    vulkanWrapper.vkGetImageMemoryRequirements(device, swapchainImage->image, &requirements);

    VkMemoryAllocateInfo memoryInfo = {0};
    memoryInfo.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    memoryInfo.allocationSize = requirements.size;
    memoryInfo.memoryTypeIndex = getMemoryTypeIndex(requirements.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);

    result = vulkanWrapper.vkAllocateMemory(device, &memoryInfo, NULL, &swapchainImage->memory);
    if (result != VK_SUCCESS) return result;
    return vulkanWrapper.vkBindImageMemory(device, swapchainImage->image, swapchainImage->memory, 0);
}

static void imageBarrier(VkCommandBuffer commandBuffer, VkImage image, VkImageLayout oldLayout, VkImageLayout newLayout,
                         VkAccessFlags srcAccess, VkAccessFlags dstAccess, VkPipelineStageFlags srcStage, VkPipelineStageFlags dstStage) {
    VkImageMemoryBarrier barrier = {0};
    barrier.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    barrier.srcAccessMask = srcAccess;
    barrier.dstAccessMask = dstAccess;
    barrier.oldLayout = oldLayout;
    barrier.newLayout = newLayout;
    barrier.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    barrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    barrier.image = image;
    barrier.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    barrier.subresourceRange.levelCount = 1;
    barrier.subresourceRange.layerCount = 1;
    vulkanWrapper.vkCmdPipelineBarrier(commandBuffer, srcStage, dstStage, 0, 0, NULL, 0, NULL, 1, &barrier);
}

static VkResult beginCommandBuffer(XWindowSwapchain* swapchain, VkCommandBuffer* commandBuffer) {
    VkCommandBufferAllocateInfo allocateInfo = {0};
    allocateInfo.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
    allocateInfo.commandPool = swapchain->commandPool;
    allocateInfo.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
    allocateInfo.commandBufferCount = 1;
    VkResult result = vulkanWrapper.vkAllocateCommandBuffers(swapchain->device, &allocateInfo, commandBuffer);
    if (result != VK_SUCCESS) return result;

    VkCommandBufferBeginInfo beginInfo = {0};
    beginInfo.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    return vulkanWrapper.vkBeginCommandBuffer(*commandBuffer, &beginInfo);
}

/** 预先录好：交换链图 → 窗口缓冲区（present），上一张交换链内部图 → 交换链图（acquire 时恢复内容，避免动用窗口 AHardwareBuffer）。 */
static VkResult recordCopyCommands(XWindowSwapchain* swapchain, int imageIndex) {
    XWindowSwapchain_Image* swapchainImage = &swapchain->images[imageIndex];
    VkImageCopy region = {0};
    region.srcSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    region.srcSubresource.layerCount = 1;
    region.dstSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    region.dstSubresource.layerCount = 1;
    region.extent.width = swapchain->imageExtent.width;
    region.extent.height = swapchain->imageExtent.height;
    region.extent.depth = 1;

    VkResult result;
    for (int k = 0; k < XWINDOW_SWAPCHAIN_WINDOW_BUFFERS; k++) {
        VkImage windowImage = swapchain->windowImages[k];
        VkCommandBuffer cmd;

        // present 前游戏已经把图转成 PRESENT_SRC；窗口缓冲区一直是 GENERAL（见文件开头）。
        if ((result = beginCommandBuffer(swapchain, &cmd)) != VK_SUCCESS) return result;
        imageBarrier(cmd, swapchainImage->image, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                     0, VK_ACCESS_TRANSFER_READ_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
        imageBarrier(cmd, windowImage, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                     VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_TRANSFER_READ_BIT, VK_ACCESS_TRANSFER_WRITE_BIT,
                     VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
        vulkanWrapper.vkCmdCopyImage(cmd, swapchainImage->image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                                     windowImage, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &region);
        imageBarrier(cmd, swapchainImage->image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                     VK_ACCESS_TRANSFER_READ_BIT, 0, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT);
        imageBarrier(cmd, windowImage, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_GENERAL,
                     VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_MEMORY_READ_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT);
        if ((result = vulkanWrapper.vkEndCommandBuffer(cmd)) != VK_SUCCESS) return result;
        swapchainImage->copyCommandBuffers[k] = cmd;
    }

    for (int src = 0; src < swapchain->imageCount; src++) {
        if (src == imageIndex) {
            swapchainImage->restoreFromImage[src] = VK_NULL_HANDLE;
            continue;
        }
        VkImage srcImage = swapchain->images[src].image;
        VkCommandBuffer cmd;
        if ((result = beginCommandBuffer(swapchain, &cmd)) != VK_SUCCESS) return result;
        imageBarrier(cmd, srcImage, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                     VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_TRANSFER_READ_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
        imageBarrier(cmd, swapchainImage->image, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                     0, VK_ACCESS_TRANSFER_WRITE_BIT, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
        vulkanWrapper.vkCmdCopyImage(cmd, srcImage, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                                     swapchainImage->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &region);
        imageBarrier(cmd, srcImage, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                     VK_ACCESS_TRANSFER_READ_BIT, 0, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT);
        imageBarrier(cmd, swapchainImage->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                     VK_ACCESS_TRANSFER_WRITE_BIT, 0, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT);
        if ((result = vulkanWrapper.vkEndCommandBuffer(cmd)) != VK_SUCCESS) return result;
        swapchainImage->restoreFromImage[src] = cmd;
    }

    VkFenceCreateInfo fenceInfo = {0};
    fenceInfo.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
    return vulkanWrapper.vkCreateFence(swapchain->device, &fenceInfo, NULL, &swapchainImage->copyFence);
}

/** 窗口缓冲区一次性转成 GENERAL，之后的复制都在 GENERAL 上进行，不再丢弃内容。 */
static bool transitionWindowBuffersToGeneral(XWindowSwapchain* swapchain) {
    VkCommandBuffer cmd;
    if (beginCommandBuffer(swapchain, &cmd) != VK_SUCCESS) return false;
    for (int k = 0; k < XWINDOW_SWAPCHAIN_WINDOW_BUFFERS; k++) {
        imageBarrier(cmd, swapchain->windowImages[k], VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL,
                     0, VK_ACCESS_MEMORY_READ_BIT, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT);
    }
    if (vulkanWrapper.vkEndCommandBuffer(cmd) != VK_SUCCESS) return false;

    VkFenceCreateInfo fenceInfo = {0};
    fenceInfo.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
    VkFence fence;
    if (vulkanWrapper.vkCreateFence(swapchain->device, &fenceInfo, NULL, &fence) != VK_SUCCESS) return false;

    VkSubmitInfo submitInfo = {0};
    submitInfo.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    submitInfo.commandBufferCount = 1;
    submitInfo.pCommandBuffers = &cmd;
    bool ok = vulkanWrapper.vkQueueSubmit(swapchain->queue, 1, &submitInfo, fence) == VK_SUCCESS &&
              vulkanWrapper.vkWaitForFences(swapchain->device, 1, &fence, VK_TRUE, UINT64_MAX) == VK_SUCCESS;
    vulkanWrapper.vkDestroyFence(swapchain->device, fence, NULL);
    return ok;
}

/** 等复制完成后让 Java 换上这份窗口缓冲区；按 present 的顺序处理。 */
static void* presenterThread(void* param) {
    XWindowSwapchain* swapchain = param;
    uint32_t affinityEpoch = 0;
    winlator_ensureBigCores(&affinityEpoch);
    JNIEnv* env = NULL;
    (*swapchain->jmethods->jvm)->AttachCurrentThread(swapchain->jmethods->jvm, &env, NULL);

    while (true) {
        pthread_mutex_lock(&swapchain->mutex);
        while (swapchain->pendingCount == 0 && !swapchain->quit) pthread_cond_wait(&swapchain->cond, &swapchain->mutex);
        if (swapchain->quit && swapchain->pendingCount == 0) {
            pthread_mutex_unlock(&swapchain->mutex);
            break;
        }
        XWindowSwapchain_Present present = swapchain->pending[0];
        for (int i = 1; i < swapchain->pendingCount; i++) swapchain->pending[i - 1] = swapchain->pending[i];
        swapchain->pendingCount--;
        swapchain->processingImage = present.imageIndex;
        pthread_mutex_unlock(&swapchain->mutex);

        winlator_ensureBigCores(&affinityEpoch);
        vulkanWrapper.vkWaitForFences(swapchain->device, 1, &swapchain->images[present.imageIndex].copyFence, VK_TRUE, UINT64_MAX);
        (*env)->CallVoidMethod(env, swapchain->jmethods->obj, swapchain->jmethods->showWindowBuffer, swapchain->windowId, present.windowBuffer);

        pthread_mutex_lock(&swapchain->mutex);
        if (swapchain->displayedWindowBuffer != present.windowBuffer) {
            swapchain->previousDisplayedWindowBuffer = swapchain->displayedWindowBuffer;
        }
        swapchain->displayedWindowBuffer = present.windowBuffer;
        swapchain->processingImage = -1;
        pthread_cond_broadcast(&swapchain->cond);
        pthread_mutex_unlock(&swapchain->mutex);
    }

    (*swapchain->jmethods->jvm)->DetachCurrentThread(swapchain->jmethods->jvm);
    return NULL;
}

int getSurfaceMinImageCount() {
    return 2;
}

VkSurfaceFormatKHR* getSurfaceFormats(uint32_t* formatCount) {
    static const VkFormat supportedFormats[] = {VK_FORMAT_B8G8R8A8_UNORM, VK_FORMAT_B8G8R8A8_SRGB, VK_FORMAT_R8G8B8A8_UNORM, VK_FORMAT_R8G8B8A8_SRGB};
    int supportedFormatCount = ARRAY_SIZE(supportedFormats);
    VkSurfaceFormatKHR* surfaceFormats = calloc(supportedFormatCount, sizeof(VkSurfaceFormatKHR));

    if (formatCount) *formatCount = supportedFormatCount;

    for (int i = 0; i < supportedFormatCount; i++) {
        surfaceFormats[i].format = supportedFormats[i];
        surfaceFormats[i].colorSpace = VK_COLOR_SPACE_SRGB_NONLINEAR_KHR;
    }

    return surfaceFormats;
}

static void destroyImages(VkDevice device, XWindowSwapchain* swapchain) {
    for (int i = 0; i < swapchain->imageCount; i++) {
        XWindowSwapchain_Image* image = &swapchain->images[i];
        if (image->copyFence) vulkanWrapper.vkDestroyFence(device, image->copyFence, NULL);
        if (image->image) vulkanWrapper.vkDestroyImage(device, image->image, NULL);
        if (image->memory) vulkanWrapper.vkFreeMemory(device, image->memory, NULL);
        memset(image, 0, sizeof(XWindowSwapchain_Image));
    }
    if (swapchain->commandPool) vulkanWrapper.vkDestroyCommandPool(device, swapchain->commandPool, NULL);
    swapchain->commandPool = VK_NULL_HANDLE;
    for (int k = 0; k < XWINDOW_SWAPCHAIN_WINDOW_BUFFERS; k++) {
        if (swapchain->windowImages[k]) vulkanWrapper.vkDestroyImage(device, swapchain->windowImages[k], NULL);
        if (swapchain->windowMemories[k]) vulkanWrapper.vkFreeMemory(device, swapchain->windowMemories[k], NULL);
        swapchain->windowImages[k] = VK_NULL_HANDLE;
        swapchain->windowMemories[k] = VK_NULL_HANDLE;
    }
}

static bool createBufferedImages(VkDevice device, uint32_t graphicsQueueIndex, XWindowSwapchain* swapchain) {
    for (int k = 0; k < XWINDOW_SWAPCHAIN_WINDOW_BUFFERS; k++) {
        VkImageUsageFlags usage = VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
        if (importHardwareBuffer(device, swapchain, getWindowBuffer(swapchain, k), usage,
                                 &swapchain->windowImages[k], &swapchain->windowMemories[k]) != VK_SUCCESS) return false;
    }

    VkCommandPoolCreateInfo poolInfo = {0};
    poolInfo.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
    poolInfo.queueFamilyIndex = graphicsQueueIndex;
    if (vulkanWrapper.vkCreateCommandPool(device, &poolInfo, NULL, &swapchain->commandPool) != VK_SUCCESS) return false;
    if (!transitionWindowBuffersToGeneral(swapchain)) return false;

    for (int i = 0; i < swapchain->imageCount; i++) {
        if (createOffscreenImage(device, swapchain, &swapchain->images[i]) != VK_SUCCESS) return false;
    }
    for (int i = 0; i < swapchain->imageCount; i++) {
        if (recordCopyCommands(swapchain, i) != VK_SUCCESS) return false;
    }
    return true;
}

XWindowSwapchain* XWindowSwapchain_create(VkDevice device, uint32_t graphicsQueueIndex, VkSwapchainCreateInfoKHR* swapchainInfo, JMethods* jmethods, int windowId) {
    XWindowSwapchain* swapchain = calloc(1, sizeof(XWindowSwapchain));
    swapchain->windowId = windowId;
    swapchain->imageFormat = swapchainInfo->imageFormat;
    swapchain->imageUsage = swapchainInfo->imageUsage;
    memcpy(&swapchain->imageExtent, &swapchainInfo->imageExtent, sizeof(VkExtent2D));
    swapchain->jmethods = jmethods;
    swapchain->device = device;
    vulkanWrapper.vkGetDeviceQueue(device, graphicsQueueIndex, 0, &swapchain->queue);

    uint32_t imageCount = swapchainInfo->minImageCount;
    if (imageCount < 2) imageCount = 2;
    if (imageCount > MAX_SWAPCHAIN_IMAGES) imageCount = MAX_SWAPCHAIN_IMAGES;
    swapchain->imageCount = imageCount;
    swapchain->images = calloc(imageCount, sizeof(XWindowSwapchain_Image));

    if (createBufferedImages(device, graphicsQueueIndex, swapchain)) {
        swapchain->buffered = true;
        swapchain->processingImage = -1;
        swapchain->displayedWindowBuffer = 0;
        swapchain->previousDisplayedWindowBuffer = 0;
        swapchain->lastPresentedImage = -1;
        swapchain->nextWindowBuffer = 1;
        pthread_mutex_init(&swapchain->mutex, NULL);
        pthread_cond_init(&swapchain->cond, NULL);
        pthread_create(&swapchain->presenterThread, NULL, presenterThread, swapchain);
        return swapchain;
    }

    // 退回上游的单缓冲：直接在窗口缓冲区上画。
    destroyImages(device, swapchain);
    MEMFREE(swapchain->images);
    swapchain->imageCount = 1;
    swapchain->images = calloc(1, sizeof(XWindowSwapchain_Image));
    if (importHardwareBuffer(device, swapchain, getWindowHardwareBuffer(swapchain), swapchain->imageUsage,
                             &swapchain->images[0].image, &swapchain->images[0].memory) != VK_SUCCESS) {
        MEMFREE(swapchain->images);
        MEMFREE(swapchain);
        return NULL;
    }
    return swapchain;
}

void XWindowSwapchain_destroy(VkDevice device, XWindowSwapchain* swapchain) {
    if (!swapchain) return;

    if (swapchain->buffered) {
        pthread_mutex_lock(&swapchain->mutex);
        swapchain->quit = true;
        pthread_cond_broadcast(&swapchain->cond);
        pthread_mutex_unlock(&swapchain->mutex);
        pthread_join(swapchain->presenterThread, NULL);
        pthread_mutex_destroy(&swapchain->mutex);
        pthread_cond_destroy(&swapchain->cond);

        for (int i = 0; i < swapchain->imageCount; i++) {
            if (swapchain->images[i].copySubmitted) {
                vulkanWrapper.vkWaitForFences(device, 1, &swapchain->images[i].copyFence, VK_TRUE, UINT64_MAX);
            }
        }
    }

    destroyImages(device, swapchain);
    MEMFREE(swapchain->images);
    MEMFREE(swapchain);
}

VkResult XWindowSwapchain_acquireNextImage(XWindowSwapchain* swapchain, uint64_t timeout, VkSemaphore signalSemaphore, VkFence fence, uint32_t* imageIndex) {
    VkExtent2D windowSize;
    getWindowExtent(swapchain->jmethods, swapchain->windowId, &windowSize);
    if (swapchain->imageExtent.width != windowSize.width || swapchain->imageExtent.height != windowSize.height) {
        return VK_ERROR_SURFACE_LOST_KHR;
    }

    uint32_t index = 0;
    if (swapchain->buffered) {
        index = swapchain->nextImage;
        swapchain->nextImage = (swapchain->nextImage + 1) % swapchain->imageCount;

        // 这张图还在等 presenter 处理时要等；重置 fence 前 presenter 必须已经不再等它。
        pthread_mutex_lock(&swapchain->mutex);
        while (true) {
            bool busy = swapchain->processingImage == (int)index;
            for (int i = 0; i < swapchain->pendingCount && !busy; i++) busy = swapchain->pending[i].imageIndex == (int)index;
            if (!busy) break;
            pthread_cond_wait(&swapchain->cond, &swapchain->mutex);
        }
        pthread_mutex_unlock(&swapchain->mutex);

        XWindowSwapchain_Image* image = &swapchain->images[index];
        if (image->copySubmitted) {
            vulkanWrapper.vkWaitForFences(swapchain->device, 1, &image->copyFence, VK_TRUE, UINT64_MAX);
            vulkanWrapper.vkResetFences(swapchain->device, 1, &image->copyFence);
            image->copySubmitted = false;
        }
    }

    // 已经显示过画面时，先把上一张内部交换链图的内容复制回这张图（避免触碰正在显示的窗口 AHardwareBuffer）。
    bool restore = swapchain->buffered && swapchain->presentedOnce &&
                   swapchain->lastPresentedImage >= 0 && swapchain->lastPresentedImage != (int)index;
    if (signalSemaphore || fence || restore) {
        VkSubmitInfo submitInfo = {0};
        submitInfo.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
        if (restore) {
            submitInfo.commandBufferCount = 1;
            submitInfo.pCommandBuffers = &swapchain->images[index].restoreFromImage[swapchain->lastPresentedImage];
        }
        if (signalSemaphore) {
            submitInfo.pSignalSemaphores = &signalSemaphore;
            submitInfo.signalSemaphoreCount = 1;
        }

        VkResult result = vulkanWrapper.vkQueueSubmit(swapchain->queue, 1, &submitInfo, fence);
        if (result == VK_ERROR_DEVICE_LOST) return result;
    }

    *imageIndex = index;
    return VK_SUCCESS;
}

static bool isSwapchainBufferBusyLocked(const XWindowSwapchain* swapchain, int index) {
    if (swapchain->displayedWindowBuffer == index || swapchain->previousDisplayedWindowBuffer == index) return true;
    for (int i = 0; i < swapchain->pendingCount; i++) {
        if (swapchain->pending[i].windowBuffer == index) return true;
    }
    return false;
}

static bool isWindowBufferBusyInGL(const XWindowSwapchain* swapchain, int index) {
    if (!swapchain->jmethods->isWindowBufferBusy) return false;
    return (*swapchain->jmethods->env)->CallBooleanMethod(swapchain->jmethods->env, swapchain->jmethods->obj,
                                                          swapchain->jmethods->isWindowBufferBusy, swapchain->windowId, index);
}

static int pickNextWindowBuffer(XWindowSwapchain* swapchain) {
    int candidates[XWINDOW_SWAPCHAIN_WINDOW_BUFFERS];
    int candidateCount = 0;

    pthread_mutex_lock(&swapchain->mutex);
    while (!swapchain->quit) {
        candidateCount = 0;
        for (int offset = 0; offset < XWINDOW_SWAPCHAIN_WINDOW_BUFFERS; offset++) {
            int cand = (swapchain->nextWindowBuffer + offset) % XWINDOW_SWAPCHAIN_WINDOW_BUFFERS;
            if (!isSwapchainBufferBusyLocked(swapchain, cand)) {
                candidates[candidateCount++] = cand;
            }
        }
        if (candidateCount > 0) break;
        pthread_cond_wait(&swapchain->cond, &swapchain->mutex);
    }
    pthread_mutex_unlock(&swapchain->mutex);

    if (swapchain->quit || candidateCount == 0) return -1;

    if (swapchain->jmethods->getBusyWindowBuffersMask) {
        int busyMask = (*swapchain->jmethods->env)->CallIntMethod(swapchain->jmethods->env, swapchain->jmethods->obj,
                                                                  swapchain->jmethods->getBusyWindowBuffersMask, swapchain->windowId);
        for (int i = 0; i < candidateCount; i++) {
            if ((busyMask & (1 << candidates[i])) == 0) return candidates[i];
        }
    }
    else {
        for (int i = 0; i < candidateCount; i++) {
            if (!isWindowBufferBusyInGL(swapchain, candidates[i])) return candidates[i];
        }
    }

    int fallback = candidates[0];
    if (swapchain->jmethods->waitWindowBufferFree) {
        (*swapchain->jmethods->env)->CallVoidMethod(swapchain->jmethods->env, swapchain->jmethods->obj,
                                                    swapchain->jmethods->waitWindowBufferFree, swapchain->windowId, fallback);
    }
    return fallback;
}

void XWindowSwapchain_presentImage(XWindowSwapchain* swapchain, uint32_t imageIndex, uint32_t waitSemaphoreCount, const VkSemaphore* waitSemaphores) {
    if (!swapchain->buffered || imageIndex >= swapchain->imageCount) {
        (*swapchain->jmethods->env)->CallVoidMethod(swapchain->jmethods->env, swapchain->jmethods->obj,
                                                    swapchain->jmethods->updateWindowContent, swapchain->windowId);
        return;
    }

    // 优先从 5 份窗口缓冲区中选出既不在展示/排队、也没被 GL 采样的槽位，避免无谓等待。
    int target = pickNextWindowBuffer(swapchain);
    if (target < 0) return;
    swapchain->nextWindowBuffer = (target + 1) % XWINDOW_SWAPCHAIN_WINDOW_BUFFERS;

    XWindowSwapchain_Image* image = &swapchain->images[imageIndex];
    VkPipelineStageFlags waitStages[waitSemaphoreCount > 0 ? waitSemaphoreCount : 1];
    for (int i = 0; i < waitSemaphoreCount; i++) waitStages[i] = VK_PIPELINE_STAGE_TRANSFER_BIT;

    VkSubmitInfo submitInfo = {0};
    submitInfo.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    submitInfo.waitSemaphoreCount = waitSemaphoreCount;
    submitInfo.pWaitSemaphores = waitSemaphores;
    submitInfo.pWaitDstStageMask = waitStages;
    submitInfo.commandBufferCount = 1;
    submitInfo.pCommandBuffers = &image->copyCommandBuffers[target];

    if (vulkanWrapper.vkQueueSubmit(swapchain->queue, 1, &submitInfo, image->copyFence) != VK_SUCCESS) return;
    image->copySubmitted = true;
    swapchain->presentedOnce = true;
    swapchain->lastPresentedImage = (int)imageIndex;

    pthread_mutex_lock(&swapchain->mutex);
    if (swapchain->pendingCount < (int)ARRAY_SIZE(swapchain->pending)) {
        swapchain->pending[swapchain->pendingCount].imageIndex = imageIndex;
        swapchain->pending[swapchain->pendingCount].windowBuffer = target;
        swapchain->pendingCount++;
    }
    pthread_cond_broadcast(&swapchain->cond);
    pthread_mutex_unlock(&swapchain->mutex);
}
