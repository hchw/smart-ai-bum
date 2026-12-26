package io.dsh.smartalbum;

/** In-process progress snapshot shared by the foreground indexer and the UI. */
public final class IndexStatus {
    public static volatile boolean running;
    public static volatile boolean completed;
    public static volatile String stage = "等待开始";
    public static volatile int processed;
    public static volatile int total;
    public static volatile int faces;

    private IndexStatus() {
    }
}
