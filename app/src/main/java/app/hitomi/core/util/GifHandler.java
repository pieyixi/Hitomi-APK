package app.hitomi.core.util;

import android.graphics.Bitmap;

public class GifHandler {

    private long gifAddr;

    public GifHandler(String path) {
        this.gifAddr = path != null ? loadPath(path) : 0L;
    }

    static {
        System.loadLibrary("hitomi");
    }

    private native long loadPath(String path);
    public native int getWidth(long ndkGif);
    public native int getHeight(long ndkGif);
    public native int updateFrame(long ndkGif, Bitmap bitmap);
    private native void nativeClose(long ndkGif);

    public synchronized boolean isValid() {
        return gifAddr != 0L;
    }

    public synchronized int getWidth() {
        return gifAddr != 0L ? getWidth(gifAddr) : 0;
    }

    public synchronized int getHeight() {
        return gifAddr != 0L ? getHeight(gifAddr) : 0;
    }

    public synchronized int updateFrame(Bitmap bitmap) {
        if (gifAddr == 0L || bitmap == null || bitmap.isRecycled()) {
            return -1;
        }
        return updateFrame(gifAddr, bitmap);
    }

    public synchronized void close() {
        if (gifAddr != 0L) {
            nativeClose(gifAddr);
            gifAddr = 0L;
        }
    }
}
