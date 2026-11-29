package com.winlator;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import com.winlator.container.Container;
import com.winlator.core.CPUAffinity;
import com.winlator.box64.Box64Preset;
import com.winlator.container.AudioDrivers;
import com.winlator.container.ContainerManager;
import com.winlator.container.DXWrappers;
import com.winlator.core.CJKFonts;
import com.winlator.core.KeyValueSet;
import com.winlator.widget.FrameRating;
import com.winlator.xenvironment.RootFS;
import com.winlator.xenvironment.RootFSInstaller;

import java.io.File;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.Executors;

/**
 * Gal4Android：供 Gal4Android 直接启动游戏的入口。
 *
 * 内嵌在 Gal4Android 里，不对外导出，和其他 Winlator 组件一起跑在 :wine 进程中。
 * 按名字查找游戏专属的容器，不存在时用传入的配置创建，然后直接运行 exe。
 * 游戏退出时，XServerDisplayActivity 通过 {@link #reportExit} 回调游玩时长。
 */
public class ExternalLaunchActivity extends Activity {
    public static final String EXTRA_CONTAINER_NAME = "gal4android.container_name";
    /** 创建容器时使用的配置，JSON 对象，键与 Container.loadData 相同（screenSize、envVars、graphicsDriver、dxwrapper 等）。 */
    public static final String EXTRA_CONTAINER_CONFIG = "gal4android.container_config";
    /** 游戏主程序的 Unix 路径，例如 /storage/emulated/0/Download/Games/xxx/game.exe。 */
    public static final String EXTRA_EXEC_PATH = "gal4android.exec_path";
    /** Gal4Android 提供的 PendingIntent，启动失败或游戏退出时回调。 */
    public static final String EXTRA_CALLBACK = "gal4android.callback";
    public static final String EXTRA_SHOW_FPS = "gal4android.show_fps";
    public static final String EXTRA_STARTED_AT = "gal4android.started_at";
    public static final String EXTRA_PLAY_SECONDS = "gal4android.play_seconds";
    public static final String EXTRA_ERROR = "gal4android.error";

    private static final int REQUEST_STORAGE = 1;

    private String containerName;
    private String containerConfig;
    private String execPath;
    private PendingIntent callback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        containerName = intent.getStringExtra(EXTRA_CONTAINER_NAME);
        containerConfig = intent.getStringExtra(EXTRA_CONTAINER_CONFIG);
        execPath = intent.getStringExtra(EXTRA_EXEC_PATH);
        callback = intent.getParcelableExtra(EXTRA_CALLBACK);

        if (containerName == null || execPath == null) {
            fail("缺少启动参数");
            return;
        }

        RootFS rootFS = RootFS.find(this);
        if (!rootFS.isValid() || rootFS.getVersion() < RootFSInstaller.LATEST_VERSION) {
            // 首次运行要解压 rootfs，这个流程在 MainActivity 里（同时申请存储权限）。
            // 不触发 callback：否则 Gal4Android 会立刻被拉回前台，盖住 Winlator 的初始化界面。
            Toast.makeText(this, "运行环境首次使用需要初始化，请等 Wine 运行环境初始化完成后再启动游戏", Toast.LENGTH_LONG).show();
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
            return;
        }

        if (!hasStoragePermission()) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
            return;
        }
        prepareContainer();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_STORAGE) return;
        if (hasStoragePermission()) prepareContainer();
        else fail("没有存储权限，无法读取游戏文件");
    }

    private boolean hasStoragePermission() {
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
               checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void prepareContainer() {
        ContainerManager manager = new ContainerManager(this);
        Container existing = findContainer(manager);
        if (existing != null) {
            if (CJKFonts.isInstalled(existing.getRootDir())) launch(existing);
            else installFontsAndLaunch(existing);
            return;
        }

        JSONObject data;
        try {
            data = containerConfig != null ? new JSONObject(containerConfig) : new JSONObject();
            data.put("name", containerName);
            String cores = CPUAffinity.getGameCoreList();
            if (cores != null) {
                data.put("cpuList", cores);
                data.put("cpuListWoW64", cores);
            }
        }
        catch (JSONException e) {
            fail("容器配置格式错误");
            return;
        }

        Toast.makeText(this, "正在为游戏创建运行环境…", Toast.LENGTH_SHORT).show();
        manager.createContainerAsync(data, (container) -> {
            if (container != null) launch(container);
            else fail("创建容器失败");
        });
    }

    /** 按精确名称查找容器；游戏改名后按末尾的 `[id前缀]` 找回原容器并同步名称。 */
    private Container findContainer(ContainerManager manager) {
        Container matchedById = null;
        int open = containerName.lastIndexOf('[');
        String idSuffix = (open >= 0 && containerName.endsWith("]") && containerName.length() - open >= 10)
            ? containerName.substring(open)
            : null;
        for (Container container : manager.getContainers()) {
            String name = container.getName();
            if (containerName.equals(name)) return container;
            if (matchedById == null && idSuffix != null && name != null && name.endsWith(idSuffix)) {
                matchedById = container;
            }
        }
        if (matchedById != null) {
            matchedById.setName(containerName);
            matchedById.saveData();
        }
        return matchedById;
    }

    /**
     * 游戏窗口出现时 Winlator 会按容器的核心列表设置游戏进程的亲和性，没设置时用全部核心，
     * 会把继承来的“只用性能核心”覆盖掉（见 {@link CPUAffinity}）。老容器在这里补上。
     */
    private void applyPerformanceCores(Container container) {
        String cores = CPUAffinity.getGameCoreList();
        if (cores == null) return;
        String current = container.getCPUList();
        boolean migrated = "2".equals(container.getExtra("gal4androidCoreProfile"));
        boolean shouldSet = current == null || (!migrated && current.equals(CPUAffinity.getPerformanceCoreList()));
        if (!shouldSet && migrated) return;
        if (shouldSet) {
            container.setCPUList(cores);
            container.setCPUListWoW64(cores);
        }
        container.putExtra("gal4androidCoreProfile", "2");
        container.saveData();
    }

    /**
     * 按 B 站教程（BV1im8KzzEzp，天玑/麒麟 + Winlator 10.1 的“容器 1”）统一调整一次图形和运行设置：
     * DXVK 1.10.3、Vortek 图像缓存按内存大小（6G 2048、8G 4096、12G 8192）、PulseAudio、精简启动。
     * 早期 WineD3D 容器也在这里改成 DXVK。
     * 教程里另外两项在麒麟 9000 上实测会让游戏闪退，不采用：Box64 均衡模式（Intermediate，Wine 启动几秒后退出）
     * 和自定义显卡 GT 750M（游戏进程启动后约 15 秒退出）；Box64 保持性能模式。第 3 版标记的容器套用过这两项，这里改回。
     * 只做一次并做标记；之后用户在 Winlator 设置里手动改的不会再被改掉。
     */
    private void applyGraphicsProfile(Container container) {
        String profile = container.getExtra("gal4androidGraphicsProfile");
        if (profile.equals("4")) return;
        if (DXWrappers.WINED3D.equals(container.getDXWrapper())) container.setDXWrapper(DXWrappers.DXVK);

        KeyValueSet dxvk = new KeyValueSet(container.getDXWrapperConfig());
        dxvk.put("version", "1.10.3");
        dxvk.put("framerate", "0");
        dxvk.put("maxDeviceMemory", "0");
        dxvk.put("customDevice", ""); // 不伪装显卡（DXVKConfigDialog 只在值含“:”时才写入 dxvk.conf）
        container.setDXWrapperConfig(dxvk.toString());

        KeyValueSet vortek = new KeyValueSet(container.getGraphicsDriverConfig());
        vortek.put("vkMaxVersion", "1.3");
        vortek.put("imageCacheSize", String.valueOf(imageCacheSizeForMemory()));
        container.setGraphicsDriverConfig(vortek.toString());

        container.setAudioDriver(AudioDrivers.PULSEAUDIO);
        if (profile.equals("3") || Box64Preset.INTERMEDIATE.equals(container.getBox64Preset())) {
            container.setBox64Preset(Box64Preset.PERFORMANCE);
        }
        container.setStartupSelection(Container.STARTUP_SELECTION_ESSENTIAL);
        container.putExtra("gal4androidGraphicsProfile", "4");
        container.saveData();
    }

    /** 教程里的图像缓存大小：运行内存 6G 选 2048 MB，8G 选 4096 MB，12G 及以上选 8192 MB。 */
    private int imageCacheSizeForMemory() {
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        ((ActivityManager)getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(info);
        long gb = info.totalMem >> 30; // 系统报告的总内存比标称略小（8G 机型约 7.4G）
        if (gb >= 10) return 8192;
        if (gb >= 7) return 4096;
        return 2048;
    }

    /**
     * Box64 持久翻译缓存（与 core 的 RuntimeProfile.BOX64_CACHE_ENV_VARS 相同）。老容器补上环境变量；
     * 默认目录 $HOME/.cache/box64 必须事先存在，否则 Box64 不会写缓存。
     */
    private void enableBox64Cache(Container container) {
        new File(container.getRootDir(), ".cache/box64").mkdirs();
        String envVars = container.getEnvVars();
        // 早期版本写过 BOX64_DYNACACHE_FOLDER=/home/xuser/...：Winlator 不做路径映射，这个目录在安卓上不存在，去掉它用默认目录。
        String cleaned = envVars.replaceAll("\\s*BOX64_DYNACACHE_FOLDER=\\S*", "").trim();
        if (!cleaned.contains("BOX64_DYNACACHE=")) cleaned = (cleaned + " BOX64_DYNACACHE=1").trim();
        if (cleaned.equals(envVars)) return;
        container.setEnvVars(cleaned);
        container.saveData();
    }

    /** 在加入内置中日文字体之前创建的容器，启动前补装。 */
    private void installFontsAndLaunch(Container container) {
        Handler handler = new Handler(Looper.getMainLooper());
        Executors.newSingleThreadExecutor().execute(() -> {
            CJKFonts.install(this, container.getRootDir());
            handler.post(() -> launch(container));
        });
    }

    private void applyFpsHudSetting(Container container) {
        boolean showFps = getIntent().getBooleanExtra(EXTRA_SHOW_FPS, true);
        byte currentMode = container.getHUDMode();
        if (showFps && currentMode == FrameRating.Mode.DISABLED.ordinal()) {
            container.setHUDMode((byte)FrameRating.Mode.SIMPLE.ordinal());
            container.saveData();
        }
        else if (!showFps && currentMode != FrameRating.Mode.DISABLED.ordinal()) {
            container.setHUDMode((byte)FrameRating.Mode.DISABLED.ordinal());
            container.saveData();
        }
    }

    private void launch(Container container) {
        applyPerformanceCores(container);
        applyGraphicsProfile(container);
        enableBox64Cache(container);
        applyFpsHudSetting(container);
        Intent intent = new Intent(this, XServerDisplayActivity.class);
        intent.putExtra("container_id", container.id);
        intent.putExtra("exec_path", execPath);
        intent.putExtra(EXTRA_STARTED_AT, SystemClock.elapsedRealtime());
        if (callback != null) intent.putExtra(EXTRA_CALLBACK, callback);
        startActivity(intent);
        finish();
    }

    private void fail(String message) {
        if (callback != null) {
            try {
                callback.send(this, RESULT_CANCELED, new Intent().putExtra(EXTRA_ERROR, message));
            }
            catch (PendingIntent.CanceledException e) {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            }
        }
        else Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        finish();
    }

    /**
     * 由 XServerDisplayActivity.exit() 调用。
     * @return 是否由 Gal4Android 启动（是则调用方不应再重启 Winlator 的界面）。
     */
    public static boolean reportExit(Activity activity, Intent launchIntent) {
        PendingIntent callback = launchIntent.getParcelableExtra(EXTRA_CALLBACK);
        if (callback == null) return false;
        long startedAt = launchIntent.getLongExtra(EXTRA_STARTED_AT, 0);
        long seconds = startedAt > 0 ? (SystemClock.elapsedRealtime() - startedAt) / 1000 : 0;
        try {
            callback.send(activity, RESULT_OK, new Intent().putExtra(EXTRA_PLAY_SECONDS, seconds));
        }
        catch (PendingIntent.CanceledException e) {}
        return true;
    }
}
