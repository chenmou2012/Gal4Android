#ifndef VORTEK_XWINDOW_SWAPCHAIN_H
#define VORTEK_XWINDOW_SWAPCHAIN_H

#include <android/hardware_buffer.h>
#include <pthread.h>
#include <stdbool.h>

#include "vortek.h"

#define XWINDOW_SWAPCHAIN_WINDOW_BUFFERS 5
#define XWINDOW_SWAPCHAIN_MAX_IMAGES 3

typedef struct XWindowSwapchain_Image {
    VkImage image;
    VkDeviceMemory memory;
    // Gal4Android 多缓冲（见 xwindow_swapchain.c 开头的说明）：
    // copy[k]：这张图 → 第 k 份窗口缓冲区；restoreFromImage[src]：上一张已呈递的内部图 → 这张图。
    VkCommandBuffer copyCommandBuffers[XWINDOW_SWAPCHAIN_WINDOW_BUFFERS];
    VkCommandBuffer restoreFromImage[XWINDOW_SWAPCHAIN_MAX_IMAGES];
    VkFence copyFence;
    bool copySubmitted;
} XWindowSwapchain_Image;

typedef struct XWindowSwapchain_Present {
    int imageIndex;
    int windowBuffer;
} XWindowSwapchain_Present;

typedef struct XWindowSwapchain {
    int windowId;
    XWindowSwapchain_Image* images;
    int imageCount;
    VkFormat imageFormat;
    VkExtent2D imageExtent;
    VkImageUsageFlags imageUsage;
    VkQueue queue;
    JMethods* jmethods;

    // Gal4Android 多缓冲。buffered 为 false 时走上游的单缓冲（直接画在窗口缓冲区上）。
    bool buffered;
    VkDevice device;
    uint32_t nextImage;
    VkCommandPool commandPool;
    VkImage windowImages[XWINDOW_SWAPCHAIN_WINDOW_BUFFERS];
    VkDeviceMemory windowMemories[XWINDOW_SWAPCHAIN_WINDOW_BUFFERS];
    int nextWindowBuffer;
    int lastPresentedImage;
    int displayedWindowBuffer;
    int previousDisplayedWindowBuffer;
    bool presentedOnce;

    pthread_t presenterThread;
    pthread_mutex_t mutex;
    pthread_cond_t cond;
    XWindowSwapchain_Present pending[8];
    int pendingCount;
    int processingImage;
    bool quit;
} XWindowSwapchain;

extern void getWindowExtent(JMethods* jmethods, int windowId, VkExtent2D* extent);
extern int getSurfaceMinImageCount();
extern VkSurfaceFormatKHR* getSurfaceFormats(uint32_t* formatCount);

extern XWindowSwapchain* XWindowSwapchain_create(VkDevice device, uint32_t graphicsQueueIndex, VkSwapchainCreateInfoKHR* swapchainInfo, JMethods* jmethods, int windowId);
extern void XWindowSwapchain_destroy(VkDevice device, XWindowSwapchain* swapchain);
extern VkResult XWindowSwapchain_acquireNextImage(XWindowSwapchain* swapchain, uint64_t timeout, VkSemaphore signalSemaphore, VkFence fence, uint32_t* imageIndex);
extern void XWindowSwapchain_presentImage(XWindowSwapchain* swapchain, uint32_t imageIndex, uint32_t waitSemaphoreCount, const VkSemaphore* waitSemaphores);

#endif