package com.cutbypham.tinymemo;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.os.Environment;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class MemoStorage {

    private static final String FOLDER_NAME = "tiny-memo";
    private static final SimpleDateFormat FILE_NAME_FORMAT =
            new SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US);

    private MemoStorage() {
    }

    /**
     * Primary folder: Documents/tiny-memo/
     * Keeps Music/ clean and works smoothly with Syncthing.
     */
    public static File getMemoDir(Context context) {
        File docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS);
        File dir = new File(docs, FOLDER_NAME);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        File target;
        if (dir.exists() && dir.canWrite()) {
            target = dir;
        } else {
            File appDocs = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
            File appDir = new File(appDocs, FOLDER_NAME);
            if (!appDir.exists()) {
                appDir.mkdirs();
            }
            target = appDir;
        }
        ensureNoMedia(target);
        return target;
    }

    public static String displayPath(Context context) {
        File dir = getMemoDir(context);
        String abs = dir.getAbsolutePath();
        if (abs.contains("/Documents/" + FOLDER_NAME) && !abs.contains("/Android/data/")) {
            return "Documents/" + FOLDER_NAME + "/";
        }
        return "App Documents/" + FOLDER_NAME + "/";
    }

    private static void ensureNoMedia(File dir) {
        try {
            File nomedia = new File(dir, ".nomedia");
            if (!nomedia.exists()) {
                nomedia.createNewFile();
            }
        } catch (Exception ignored) {
        }
    }

    public static File[] createTempAndFinalFiles(Context context) {
        File dir = getMemoDir(context);
        String base = FILE_NAME_FORMAT.format(new Date());
        File finalFile = new File(dir, base + ".m4a");
        int idx = 1;
        while (finalFile.exists()) {
            finalFile = new File(dir, base + "_" + idx + ".m4a");
            idx++;
        }
        File tmpFile = new File(dir, finalFile.getName() + ".tmp");
        return new File[]{tmpFile, finalFile};
    }

    public static File finalizeTempFile(File tmpFile, File finalFile) {
        if (!tmpFile.exists() || tmpFile.length() == 0L) {
            tmpFile.delete();
            return null;
        }
        if (tmpFile.renameTo(finalFile)) {
            return finalFile;
        }
        try (FileInputStream in = new FileInputStream(tmpFile);
             FileOutputStream out = new FileOutputStream(finalFile)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            tmpFile.delete();
            return finalFile;
        } catch (IOException ignored) {
            return tmpFile;
        }
    }

    public static List<MemoItem> listMemos(Context context) {
        File dir = getMemoDir(context);
        File[] files = dir.listFiles((d, name) ->
                name.toLowerCase(Locale.US).endsWith(".m4a"));
        List<MemoItem> result = new ArrayList<>();
        if (files == null) {
            return result;
        }
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
        for (File f : files) {
            if (f.isFile() && f.length() > 0L) {
                result.add(new MemoItem(
                        f,
                        f.getName(),
                        readDurationMs(f),
                        f.length(),
                        f.lastModified()
                ));
            }
        }
        return result;
    }

    public static File renameMemo(MemoItem memo, String rawName) {
        if (rawName == null) {
            return null;
        }
        String cleaned = rawName.trim().replaceAll("[\\\\/:*?\"<>|]", "_");
        if (cleaned.toLowerCase(Locale.US).endsWith(".m4a")) {
            cleaned = cleaned.substring(0, cleaned.length() - 4);
        }
        cleaned = cleaned.trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        File parent = memo.file.getParentFile();
        if (parent == null) {
            return null;
        }
        File target = new File(parent, cleaned + ".m4a");
        if (target.exists() && !target.getAbsolutePath().equals(memo.file.getAbsolutePath())) {
            return null;
        }
        return memo.file.renameTo(target) ? target : null;
    }

    public static boolean deleteMemo(MemoItem memo) {
        return memo.file.delete();
    }

    private static long readDurationMs(File file) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(file.getAbsolutePath());
            String val = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return val != null ? Long.parseLong(val) : 0L;
        } catch (Exception ignored) {
            return 0L;
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
        }
    }

    public static String formatDuration(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs);
        }
        return String.format(Locale.US, "%02d:%02d", mins, secs);
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024.0) {
            return String.format(Locale.US, "%.0f KB", kb);
        }
        return String.format(Locale.US, "%.1f MB", kb / 1024.0);
    }
}
