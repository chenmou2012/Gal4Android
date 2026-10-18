package com.winlator;

import android.Manifest;
import android.app.Activity;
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
import com.winlator.container.ContainerManager;
import com.winlator.container.DXWrappers;
import com.winlator.core.CJKFonts;
import com.winlator.xenvironment.RootFS;
import com.winlator.xenvironment.RootFSInstaller;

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
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            fail("运行环境首次使用需要初始化，请等 Wine 运行环境初始化完成后再启动游戏");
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
        for (Container container : manager.getContainers()) {
            if (containerName.equals(container.getName())) {
                if (CJKFonts.isInstalled(container.getRootDir())) launch(container);
                else installFontsAndLaunch(container);
                return;
            }
        }

        JSONObject data;
        try {
            data = containerConfig != null ? new JSONObject(containerConfig) : new JSONObject();
            data.put("name", containerName);
            String cores = CPUAffinity.getPerformanceCoreList();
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

    /**
     * 游戏窗口出现时 Winlator 会按容器的核心列表设置游戏进程的亲和性，没设置时用全部核心，
     * 会把继承来的“只用性能核心”覆盖掉（见 {@link CPUAffinity}）。老容器在这里补上。
     */
    private void applyPerformanceCores(Container container) {
        String cores = CPUAffinity.getPerformanceCoreList();
        if (cores == null || container.getCPUList() != null) return;
        container.setCPUList(cores);
        container.setCPUListWoW64(cores);
        container.saveData();
    }

    /**
     * 早期版本给 2D 引擎用 WineD3D 创建了容器，实测 DXVK 帧率高约 1/3（见 core 的 RuntimeProfile），
     * 这里迁移一次并做标记；之后用户在 Winlator 设置里手动改回 WineD3D 也不会再被改掉。
     */
    private void migrateToDXVK(Container container) {
        if (container.getExtra("gal4androidGraphicsProfile").equals("2")) return;
        if (DXWrappers.WINED3D.equals(container.getDXWrapper())) container.setDXWrapper(DXWrappers.DXVK);
        container.putExtra("gal4androidGraphicsProfile", "2");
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

    private void launch(Container container) {
        applyPerformanceCores(container);
        migrateToDXVK(container);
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
