package dev.recompendium.psx;

import android.content.res.AssetManager;
import android.os.Bundle;
import android.util.Log;

import org.libsdl.app.SDLActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Copia os arquivos do jogo (assets/game) para os arquivos privados do app na primeira execução de cada
 * versão do APK; o libmain.so muda o diretório de trabalho para lá e abre tudo por caminho relativo.
 */
public class GameActivity extends SDLActivity {
    private static final String TAG = "psxrecomp";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        try {
            stageAssets();
        } catch (Exception e) {
            Log.e(TAG, "falha ao copiar os arquivos do jogo", e);
        }
        super.onCreate(savedInstanceState);
    }

    @Override
    protected String[] getLibraries() {
        return new String[] { "main" }; // SDL3 vai estático dentro do libmain.so
    }

    @Override
    protected String[] getArguments() {
        return new String[] { "--game", "game.toml", "--disc", "disc/game.cue", "--renderer", "software", "--no-launcher" };
    }

    private void stageAssets() throws Exception {
        long version = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
        File dir = getFilesDir();
        File stamp = new File(dir, ".assets-version");
        if (stamp.exists() && readAll(stamp).equals(Long.toString(version))) return;
        copyTree(getAssets(), "game", dir);
        try (OutputStream o = new FileOutputStream(stamp)) { o.write(Long.toString(version).getBytes()); }
    }

    private static void copyTree(AssetManager am, String path, File dest) throws Exception {
        String[] children = am.list(path);
        if (children == null || children.length == 0) {
            // memory cards e saves ficam: só arquivos do APK são sobrescritos
            dest.getParentFile().mkdirs();
            byte[] buf = new byte[1 << 20];
            try (InputStream in = am.open(path); OutputStream out = new FileOutputStream(dest)) {
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            }
            return;
        }
        for (String c : children) copyTree(am, path + "/" + c, new File(dest, c));
    }

    private static String readAll(File f) throws Exception {
        try (InputStream in = new java.io.FileInputStream(f)) { return new String(in.readAllBytes()).trim(); }
    }
}
