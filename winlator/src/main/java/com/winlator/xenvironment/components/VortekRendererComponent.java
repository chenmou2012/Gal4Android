package com.winlator.xenvironment.components;

import android.content.Context;

import androidx.annotation.Keep;

import com.winlator.contentdialog.VortekConfigDialog;
import com.winlator.core.GPUHelper;
import com.winlator.core.GeneralComponents;
import com.winlator.core.KeyValueSet;
import com.winlator.renderer.GLRenderer;
import com.winlator.renderer.GPUImage;
import com.winlator.renderer.Texture;
import com.winlator.widget.XServerView;
import com.winlator.xconnector.ConnectedClient;
import com.winlator.xconnector.ConnectionHandler;
import com.winlator.xconnector.RequestHandler;
import com.winlator.xconnector.UnixSocketConfig;
import com.winlator.xconnector.XConnectorEpoll;
import com.winlator.xconnector.XInputStream;
import com.winlator.xenvironment.EnvironmentComponent;
import com.winlator.xserver.Drawable;
import com.winlator.xserver.Window;
import com.winlator.xserver.WindowManager;
import com.winlator.xserver.XResource;
import com.winlator.xserver.XResourceManager;
import com.winlator.xserver.XServer;

import java.io.IOException;
import java.util.ArrayList;

public class VortekRendererComponent extends EnvironmentComponent implements ConnectionHandler, RequestHandler, WindowManager.OnWindowModificationListener, XResourceManager.OnResourceLifecycleListener {
    private static final byte REQUEST_CODE_CREATE_CONTEXT = 1;
    private static final byte REQUEST_CODE_SEND_EXTRA_DATA = 2;
    public static final short IMAGE_CACHE_SIZE = 256;
    public static final int VK_MAX_VERSION = GPUHelper.vkMakeVersion(1, 3, 128);
    private final XServer xServer;
    private final UnixSocketConfig socketConfig;
    private XConnectorEpoll connector;
    private final Options options;
    private volatile boolean paused = false;
    private volatile boolean stopped = false;

    static {
        System.loadLibrary("vortekrenderer");
    }

    public static class Options {
        public int vkMaxVersion = VK_MAX_VERSION;
        public short maxDeviceMemory = 0;
        public short imageCacheSize = IMAGE_CACHE_SIZE;
        public byte resourceMemoryType = 0;
        public String[] exposedDeviceExtensions = null;
        public String libvulkanPath = null;

        public static Options fromKeyValueSet(Context context, KeyValueSet config) {
            if (config == null || config.isEmpty()) return new Options();

            Options options = new Options();
            String exposedDeviceExtensions = config.get("exposedDeviceExtensions", "all");
            if (!exposedDeviceExtensions.isEmpty() && !exposedDeviceExtensions.equals("all")) {
                options.exposedDeviceExtensions = exposedDeviceExtensions.split("[:|]");
            }

            String vkMaxVersion = config.get("vkMaxVersion", VortekConfigDialog.DEFAULT_VK_MAX_VERSION);
            if (!vkMaxVersion.equals(VortekConfigDialog.DEFAULT_VK_MAX_VERSION)) {
                String[] parts = vkMaxVersion.split("\\.");
                options.vkMaxVersion = GPUHelper.vkMakeVersion(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), 128);
            }

            options.maxDeviceMemory = (short)config.getInt("maxDeviceMemory");
            options.imageCacheSize = (short)config.getInt("imageCacheSize", VortekRendererComponent.IMAGE_CACHE_SIZE);
            options.resourceMemoryType = (byte)config.getInt("resourceMemoryType");

            String adrenotoolsDriver = config.get("adrenotoolsDriver");
            options.libvulkanPath = GeneralComponents.getDefinitivePath(GeneralComponents.Type.ADRENOTOOLS_DRIVER, context, adrenotoolsDriver);
            return options;
        }
    }

    public VortekRendererComponent(XServer xServer, UnixSocketConfig socketConfig, Options options) {
        this.xServer = xServer;
        this.socketConfig = socketConfig;
        this.options = options;

        String nativeLibraryDir = xServer.activity.getApplicationInfo().nativeLibraryDir;
        initVulkanWrapper(nativeLibraryDir, options.libvulkanPath);
    }

    @Override
    public void start() {
        if (connector != null) return;
        stopped = false;
        paused = false;
        xServer.windowManager.addOnWindowModificationListener(this);
        xServer.windowManager.addOnResourceLifecycleListener(this);
        connector = new XConnectorEpoll(socketConfig, this, this);
        connector.setInitialInputBufferCapacity(8);
        connector.setInitialOutputBufferCapacity(0);
        connector.start();
    }

    @Override
    public void onPause() {
        paused = true;
        GLRenderer renderer = xServer.getRenderer();
        if (renderer != null) renderer.notifyFrameWaiters();
    }

    @Override
    public void onResume() {
        paused = false;
    }

    @Override
    public void stop() {
        stopped = true;
        GLRenderer renderer = xServer.getRenderer();
        if (renderer != null) renderer.notifyFrameWaiters();
        xServer.windowManager.removeOnWindowModificationListener(this);
        xServer.windowManager.removeOnResourceLifecycleListener(this);
        if (connector != null) {
            connector.destroy();
            connector = null;
        }
        ArrayList<WindowBuffers> detached;
        synchronized (windowBuffers) {
            detached = new ArrayList<>(windowBuffers.size());
            for (int i = 0; i < windowBuffers.size(); i++) detached.add(windowBuffers.valueAt(i));
            windowBuffers.clear();
        }
        for (WindowBuffers buffers : detached) releaseSpareBuffers(buffers);
    }

    @Override
    public void onUpdateWindowGeometry(Window window, boolean resized) {
        if (resized) removeWindowBuffers(window.id);
    }

    @Override
    public void onFreeResource(XResource resource) {
        if (resource instanceof Window) removeWindowBuffers(((Window)resource).id);
    }

    private void removeWindowBuffers(int windowId) {
        WindowBuffers removed;
        synchronized (windowBuffers) {
            int index = windowBuffers.indexOfKey(windowId);
            if (index < 0) return;
            removed = windowBuffers.valueAt(index);
            windowBuffers.removeAt(index);
        }
        releaseSpareBuffers(removed);
    }

    @Keep
    private int getWindowWidth(int windowId) {
        Window window = xServer.windowManager.getWindow(windowId);
        return window != null ? window.getWidth() : 0;
    }

    @Keep
    private int getWindowHeight(int windowId) {
        Window window = xServer.windowManager.getWindow(windowId);
        return window != null ? window.getHeight() : 0;
    }

    @Keep
    private long getWindowExtent(int windowId) {
        Window window = xServer.windowManager.getWindow(windowId);
        if (window == null) return 0L;
        return (((long)window.getWidth()) << 32) | (window.getHeight() & 0xffffffffL);
    }

    @Keep
    private long getWindowHardwareBuffer(int windowId, boolean useHALPixelFormatBGRA8888) {
        Window window = xServer.windowManager.getWindow(windowId);
        if (window != null) {
            GPUImage texture = GPUImage.createOrObtain(xServer, window.getContent(), false, useHALPixelFormatBGRA8888);
            return texture.getHardwareBufferPtr();
        }
        return 0;
    }

    /**
     * Gal4Android：窗口的多份显示缓冲区（见 vortekrenderer 的 xwindow_swapchain.c）。Vortek 把新的一帧复制到
     * 当前没在显示的那一份，复制完成后再调用 {@link #showWindowBuffer} 换上去，屏幕永远不会读到写了一半的缓冲区。
     */
    private static final class WindowBuffers {
        final Drawable drawable;
        final GPUImage[] images;
        final short width;
        final short height;
        final boolean bgra;

        WindowBuffers(Drawable drawable, GPUImage[] images, short width, short height, boolean bgra) {
            this.drawable = drawable;
            this.images = images;
            this.width = width;
            this.height = height;
            this.bgra = bgra;
        }
    }

    private final android.util.SparseArray<WindowBuffers> windowBuffers = new android.util.SparseArray<>();

    @Keep
    private long getWindowBuffer(int windowId, int index, int count, boolean useHALPixelFormatBGRA8888) {
        if (count <= 0 || index < 0 || index >= count) return 0;
        Window window = xServer.windowManager.getWindow(windowId);
        if (window == null) return 0;
        Drawable drawable = window.getContent();
        if (drawable == null) return 0;

        synchronized (windowBuffers) {
            WindowBuffers buffers = windowBuffers.get(windowId);
            if (buffers != null
                && buffers.drawable == drawable
                && buffers.images.length == count
                && buffers.width == drawable.width
                && buffers.height == drawable.height
                && buffers.bgra == useHALPixelFormatBGRA8888) {
                if (index == 0) alignActiveBufferToSlotZero(drawable, buffers);
                return buffers.images[index].getHardwareBufferPtr();
            }

            WindowBuffers oldBuffers = buffers;
            boolean sameSurface = oldBuffers != null
                && oldBuffers.drawable == drawable
                && oldBuffers.width == drawable.width
                && oldBuffers.height == drawable.height
                && oldBuffers.bgra == useHALPixelFormatBGRA8888;
            GPUImage[] images = createWindowImages(drawable, count, useHALPixelFormatBGRA8888, sameSurface);
            if (oldBuffers != null) releaseSpareBuffers(oldBuffers);
            buffers = new WindowBuffers(drawable, images, drawable.width, drawable.height, useHALPixelFormatBGRA8888);
            windowBuffers.put(windowId, buffers);
            return images[index].getHardwareBufferPtr();
        }
    }

    /** 重用同一批缓冲区重新建 swapchain 时，把当前显示着的那张换到槽位 0，与 C 侧初始索引对齐。 */
    private void alignActiveBufferToSlotZero(Drawable drawable, WindowBuffers buffers) {
        synchronized (drawable.renderLock) {
            Texture current = drawable.getTexture();
            int activeIndex = findImageIndex(buffers.images, current);
            if (activeIndex > 0) {
                GPUImage tmp = buffers.images[0];
                buffers.images[0] = buffers.images[activeIndex];
                buffers.images[activeIndex] = tmp;
            }
        }
    }

    private GPUImage[] createWindowImages(Drawable drawable, int count, boolean bgra, boolean reuseActive) {
        GPUImage[] images = new GPUImage[count];
        int startIndex = 0;
        if (reuseActive) {
            synchronized (drawable.renderLock) {
                Texture current = drawable.getTexture();
                if (current instanceof GPUImage) {
                    images[0] = (GPUImage)current;
                    startIndex = 1;
                }
            }
        }
        // 新建缓冲区时先不替换 drawable 当前纹理，等首帧画完再通过 showWindowBuffer 切换，避免首帧闪黑。
        for (int i = startIndex; i < count; i++) images[i] = new GPUImage(drawable, false, bgra);
        return images;
    }

    private static int findImageIndex(GPUImage[] images, Texture target) {
        if (target == null) return -1;
        for (int i = 0; i < images.length; i++) {
            if (images[i] == target) return i;
        }
        return -1;
    }

    private void destroyTexturesAsync(Texture... textures) {
        GLRenderer renderer = xServer.getRenderer();
        XServerView view = renderer != null ? renderer.xServerView : null;
        if (view == null) return;
        for (Texture texture : textures) {
            if (texture != null) view.queueEvent(texture::destroy);
        }
    }

    /** 不再使用的缓冲区（当前显示的那份归 drawable 管，其余由这里在 GL 线程释放）。 */
    private void releaseSpareBuffers(WindowBuffers buffers) {
        Texture active;
        synchronized (buffers.drawable.renderLock) {
            active = buffers.drawable.getTexture();
        }
        for (GPUImage image : buffers.images) {
            if (image != null && image != active) destroyTexturesAsync(image);
        }
    }

    private GPUImage getTrackedWindowImage(int windowId, int index) {
        if (index < 0) return null;
        synchronized (windowBuffers) {
            WindowBuffers buffers = windowBuffers.get(windowId);
            if (buffers == null || index >= buffers.images.length) return null;
            return buffers.images[index];
        }
    }

    @Keep
    private boolean isWindowBufferBusy(int windowId, int index) {
        Window window = xServer.windowManager.getWindow(windowId);
        if (window == null || !window.attributes.isMapped() || paused || stopped) return false;
        GLRenderer renderer = xServer.getRenderer();
        if (renderer == null) return false;
        return renderer.isTextureInUse(getTrackedWindowImage(windowId, index));
    }

    @Keep
    private int getBusyWindowBuffersMask(int windowId) {
        Window window = xServer.windowManager.getWindow(windowId);
        if (window == null || !window.attributes.isMapped() || paused || stopped) return 0;
        GLRenderer renderer = xServer.getRenderer();
        if (renderer == null) return 0;
        GPUImage[] images;
        synchronized (windowBuffers) {
            WindowBuffers buffers = windowBuffers.get(windowId);
            if (buffers == null) return 0;
            images = buffers.images;
        }
        return renderer.getBusyTexturesMask(images);
    }

    @Keep
    private void waitWindowBufferFree(int windowId, int index) {
        Window window = xServer.windowManager.getWindow(windowId);
        if (window == null || !window.attributes.isMapped() || paused || stopped) return;
        GLRenderer renderer = xServer.getRenderer();
        if (renderer == null) return;
        renderer.waitUntilTextureUnused(getTrackedWindowImage(windowId, index), 6L, () -> paused || stopped);
    }

    @Keep
    private void showWindowBuffer(int windowId, int index) {
        Window window = xServer.windowManager.getWindow(windowId);
        if (window == null) return;
        Drawable drawable;
        GPUImage image;
        GPUImage[] trackedImages;
        synchronized (windowBuffers) {
            WindowBuffers buffers = windowBuffers.get(windowId);
            if (buffers == null || index < 0 || index >= buffers.images.length) return;
            drawable = buffers.drawable;
            image = buffers.images[index];
            trackedImages = buffers.images;
        }
        if (window.getContent() != drawable) return;

        Texture replaced = null;
        synchronized (drawable.renderLock) {
            Texture previous = drawable.getTexture();
            if (previous != image) {
                if (previous != null && findImageIndex(trackedImages, previous) < 0) {
                    replaced = previous;
                }
                drawable.setTexture(image);
            }
            drawable.forceUpdate();
        }
        if (replaced != null) destroyTexturesAsync(replaced);
    }

    @Keep
    private void updateWindowContent(int windowId) {
        Window window = xServer.windowManager.getWindow(windowId);
        if (window != null) {
            Drawable drawable = window.getContent();
            synchronized (drawable.renderLock) {
                drawable.forceUpdate();
            }
        }
    }

    @Override
    public void handleConnectionShutdown(ConnectedClient client) {
        if (client.getTag() != null) {
            long contextPtr = (long)client.getTag();
            destroyVkContext(contextPtr);
        }
    }

    @Override
    public void handleNewConnection(ConnectedClient client) {}

    @Override
    public boolean handleRequest(ConnectedClient client) throws IOException {
        XInputStream inputStream = client.getInputStream();
        if (inputStream.available() < 8) return false;
        int requestCode = inputStream.readInt();
        int requestLength = inputStream.readInt();

        if (requestCode == REQUEST_CODE_CREATE_CONTEXT) {
            long contextPtr = createVkContext(client.fd, options);
            if (contextPtr > 0) {
                client.setTag(contextPtr);
            }
            else connector.killConnection(client);
        }
        else if (requestCode > Short.MAX_VALUE && (requestCode >> 16) == REQUEST_CODE_SEND_EXTRA_DATA) {
            int requestId = requestCode & 0xffff;
            long contextPtr = (long)client.getTag();
            boolean success = handleExtraDataRequest(contextPtr, requestId, requestLength);
            if (!success) throw new IOException("Failed to handle extra data request.");
        }

        return true;
    }

    private native long createVkContext(int clientFd, Options options);

    private native void destroyVkContext(long contextPtr);

    private native void initVulkanWrapper(String nativeLibraryDir, String libvulkanPath);

    private native boolean handleExtraDataRequest(long contextPtr, int requestCode, int requestLength);
}
