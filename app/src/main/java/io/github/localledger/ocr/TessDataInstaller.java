package io.github.localledger.ocr;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** 内置 chi_sim+eng fast 模型；离线，不下载。 */
public final class TessDataInstaller {
    private static final String[] LANGUAGES = {"chi_sim", "eng"};

    private TessDataInstaller() {
    }

    public static File ensureInstalled(Context context) throws IOException {
        File root = new File(context.getFilesDir(), "tesseract");
        File tessdata = new File(root, "tessdata");
        if (!tessdata.exists() && !tessdata.mkdirs()) {
            throw new IOException("无法创建 OCR 模型目录 " + tessdata);
        }
        AssetManager assets = context.getAssets();
        for (String language : LANGUAGES) {
            File target = new File(tessdata, language + ".traineddata");
            if (target.isFile() && target.length() > 1024) continue;
            copyAsset(assets, "tessdata/" + language + ".traineddata", target);
        }
        return root;
    }

    private static void copyAsset(AssetManager assets, String assetName, File target)
            throws IOException {
        File temp = new File(target.getParentFile(), target.getName() + ".part");
        try (InputStream input = assets.open(assetName);
             OutputStream output = new FileOutputStream(temp)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            output.flush();
        }
        if (!temp.renameTo(target)) {
            if (target.exists() && !target.delete()) {
                throw new IOException("无法替换 " + target);
            }
            if (!temp.renameTo(target)) throw new IOException("无法安装 " + target);
        }
    }
}
