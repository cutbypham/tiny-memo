package com.cutbypham.tinymemo;

import java.io.File;

public final class MemoItem {
    public final File file;
    public final String name;
    public final long durationMs;
    public final long sizeBytes;
    public final long lastModifiedMs;

    public MemoItem(File file, String name, long durationMs, long sizeBytes, long lastModifiedMs) {
        this.file = file;
        this.name = name;
        this.durationMs = durationMs;
        this.sizeBytes = sizeBytes;
        this.lastModifiedMs = lastModifiedMs;
    }
}
