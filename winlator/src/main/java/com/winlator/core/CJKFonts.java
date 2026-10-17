package com.winlator.core;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * Gal4Android：给容器装上内置的中日文字体。
 *
 * Winlator 的 rootfs 和容器模板里没有任何 CJK 字体，Wine 窗口的菜单栏、标题栏和对话框里的中日文
 * 都会显示成方框，用 GDI 画字的游戏（如 KiriKiri）正文也一样。这里把 assets/fonts 下的
 * Noto Sans SC（SIL OFL 1.1，见同目录的许可证）复制到容器的 C:\windows\Fonts，然后：
 * <ul>
 *   <li>在 FontLink\SystemLink 里把它挂到 Tahoma 等界面字体后面，拉丁字母仍用原字体，缺的中日文字符由它补上；</li>
 *   <li>在 FontSubstitutes 里把游戏常用的中日文字体名（MS Gothic、SimSun、微软雅黑……）都替换成它。</li>
 * </ul>
 *
 * 字体是 noto-cjk 仓库 Sans/SubsetOTF/SC/NotoSansSC-Regular.otf 用 fonttools 裁剪的子集：
 * 保留 ASCII/拉丁/希腊/西里尔、标点和符号、假名、CJK 基本区（U+4E00–9FFF）、兼容汉字、全角字符，
 * 去掉 hinting，只留 vert/vrt2/halt/palt/kern 特性，约 5 MB。
 *
 * 注意：Wine 在 ANSI 代码页变化时会重写 Tahoma 等字体的 SystemLink。目前 Winlator 对中文系统
 * 传 LC_ALL=en_US.UTF-8，代码页与容器模板一致（1252），不会被重写；以后若按游戏改 LC_ALL，要在启动后重新调用 {@link #install}。
 */
public final class CJKFonts {
    public static final String FILE_NAME = "NotoSansSC-Regular.otf";
    public static final String FACE_NAME = "Noto Sans SC";
    private static final String ASSET_FILE = "fonts/"+FILE_NAME;
    private static final String LINK_ENTRY = FILE_NAME+","+FACE_NAME;

    /** 界面上用到、需要在后面补 CJK 字形的字体。MS Shell Dlg 被替换成 Tahoma，System 由 Wine 按 Tahoma 生成。 */
    private static final String[] LINKED_FONTS = {"Tahoma", "Microsoft Sans Serif", "Lucida Sans Unicode", "MS Sans Serif"};

    /** 游戏常指定的中日文字体，容器里都没有，直接替换成内置字体。 */
    private static final String[] SUBSTITUTED_FONTS = {
        "MS Gothic", "MS PGothic", "MS UI Gothic", "MS Mincho", "MS PMincho", "Meiryo", "Meiryo UI", "Yu Gothic", "Yu Gothic UI", "Yu Mincho",
        "\uFF2D\uFF33 \u30B4\u30B7\u30C3\u30AF", "\uFF2D\uFF33 \uFF30\u30B4\u30B7\u30C3\u30AF", "\uFF2D\uFF33 \u660E\u671D", "\uFF2D\uFF33 \uFF30\u660E\u671D", "\u30E1\u30A4\u30EA\u30AA",
        "SimSun", "NSimSun", "SimHei", "KaiTi", "FangSong", "Microsoft YaHei", "Microsoft YaHei UI", "DengXian",
        "\u5B8B\u4F53", "\u65B0\u5B8B\u4F53", "\u9ED1\u4F53", "\u6977\u4F53", "\u4EFF\u5B8B", "\u5FAE\u8F6F\u96C5\u9ED1", "\u7B49\u7EBF",
        "PMingLiU", "MingLiU", "Microsoft JhengHei", "\u65B0\u7D30\u660E\u9AD4", "\u7D30\u660E\u9AD4", "\u5FAE\u8EDF\u6B63\u9ED1\u9AD4"
    };

    private CJKFonts() {}

    /** 容器里是否已经装好。 */
    public static boolean isInstalled(File containerDir) {
        return getFontFile(containerDir).isFile();
    }

    /** 复制字体并写注册表，可重复调用。要读写文件，不要在主线程调用。 */
    public static boolean install(Context context, File containerDir) {
        File fontFile = getFontFile(containerDir);
        if (!fontFile.isFile() && !copyAsset(context, fontFile)) return false;

        File systemRegFile = new File(containerDir, ".wine/system.reg");
        try (WineRegistryEditor registryEditor = new WineRegistryEditor(systemRegFile)) {
            String[][] fontEntry = {{FACE_NAME+" (TrueType)", FILE_NAME}};
            registryEditor.setStringValues("Software\\Microsoft\\Windows\\CurrentVersion\\Fonts", fontEntry);
            registryEditor.setStringValues("Software\\Microsoft\\Windows NT\\CurrentVersion\\Fonts", fontEntry);

            final String systemLinkKey = "Software\\Microsoft\\Windows NT\\CurrentVersion\\FontLink\\SystemLink";
            for (String name : LINKED_FONTS) {
                String[] links = registryEditor.getMultiStringValue(systemLinkKey, name);
                ArrayList<String> newLinks = new ArrayList<>();
                newLinks.add(LINK_ENTRY);
                if (links != null) for (String link : links) if (!link.equalsIgnoreCase(LINK_ENTRY)) newLinks.add(link);
                if (links == null || !Arrays.equals(links, newLinks.toArray())) {
                    registryEditor.setMultiStringValue(systemLinkKey, name, newLinks.toArray(new String[0]));
                }
            }

            String[][] substitutes = new String[SUBSTITUTED_FONTS.length][];
            for (int i = 0; i < SUBSTITUTED_FONTS.length; i++) substitutes[i] = new String[]{SUBSTITUTED_FONTS[i], FACE_NAME};
            registryEditor.setStringValues("Software\\Microsoft\\Windows NT\\CurrentVersion\\FontSubstitutes", substitutes);
        }
        return true;
    }

    private static File getFontFile(File containerDir) {
        return new File(containerDir, ".wine/drive_c/windows/Fonts/"+FILE_NAME);
    }

    private static boolean copyAsset(Context context, File dstFile) {
        File parent = dstFile.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) return false;
        File tempFile = new File(parent, dstFile.getName()+".tmp");
        try (InputStream inStream = context.getAssets().open(ASSET_FILE);
             FileOutputStream outStream = new FileOutputStream(tempFile)) {
            if (!StreamUtils.copy(inStream, outStream)) throw new IOException("copy failed");
        }
        catch (IOException e) {
            tempFile.delete();
            return false;
        }
        return tempFile.renameTo(dstFile);
    }
}
