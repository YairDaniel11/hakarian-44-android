package il.hakarian.lite;

import il.hakarian.voice.NakdimonText;

import java.io.Closeable;
import java.io.File;

/** מודל הניקוד (Nakdimon, רישיון MIT) על ONNX Runtime שבאפליקציה. */
final class NakdimonOrt implements NakdimonText.Model, Closeable {
    private long handle;

    private NakdimonOrt(long handle) {
        this.handle = handle;
    }

    /** null אם הקובץ חסר או שהטעינה נכשלה (Native.lastError() מסביר). */
    static NakdimonOrt load(File onnx, int threads) {
        if (!onnx.isFile()) return null;
        long h = Native.load(onnx.getAbsolutePath(), threads);
        return h == 0 ? null : new NakdimonOrt(h);
    }

    @Override
    public synchronized int[][] run(float[] ids) {
        if (handle == 0 || ids.length == 0) return null;
        int[] flat = Native.nakdimon(handle, ids);
        int n = ids.length;
        if (flat == null || flat.length != 3 * n) return null;
        int[][] out = new int[3][n];
        for (int k = 0; k < 3; k++) System.arraycopy(flat, k * n, out[k], 0, n);
        return out;
    }

    @Override
    public synchronized void close() {
        if (handle != 0) {
            Native.free(handle);
            handle = 0;
        }
    }
}
