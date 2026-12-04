package il.hakarian.lite;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** הגדרות קול בפורמט Piper (קובץ ה-json שליד ה-onnx) והמרת IPA למזהי פונמות. */
final class PiperVoice {
    int sampleRate = 22050;
    float noiseScale = 0.667f;
    float lengthScale = 1.0f;
    float noiseW = 0.8f;
    int numSpeakers = 1;
    final Map<Integer, int[]> idMap = new HashMap<>();
    int skippedKeys; // מפתחות של יותר מתו אחד (לא נתמכים בניסיון הזה)

    static PiperVoice fromConfig(File json) throws Exception {
        JSONObject o = new JSONObject(readUtf8(json));
        PiperVoice v = new PiperVoice();
        JSONObject audio = o.optJSONObject("audio");
        if (audio != null) v.sampleRate = audio.optInt("sample_rate", v.sampleRate);
        JSONObject inf = o.optJSONObject("inference");
        if (inf != null) {
            v.noiseScale = (float) inf.optDouble("noise_scale", v.noiseScale);
            v.lengthScale = (float) inf.optDouble("length_scale", v.lengthScale);
            v.noiseW = (float) inf.optDouble("noise_w", v.noiseW);
        }
        v.numSpeakers = o.optInt("num_speakers", 1);
        JSONObject map = o.getJSONObject("phoneme_id_map");
        Iterator<String> keys = map.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            if (k.codePointCount(0, k.length()) != 1) { v.skippedKeys++; continue; }
            JSONArray arr = map.getJSONArray(k);
            int[] ids = new int[arr.length()];
            for (int i = 0; i < ids.length; i++) ids[i] = arr.getInt(i);
            v.idMap.put(k.codePointAt(0), ids);
        }
        if (!v.idMap.containsKey((int) '^') || !v.idMap.containsKey((int) '$') || !v.idMap.containsKey((int) '_')) {
            throw new IllegalStateException("phoneme_id_map חסר ^ / $ / _");
        }
        return v;
    }

    /**
     * המרה כמו ב-Piper: ^ ואחריו ריפוד, כל פונמה ואחריה ריפוד (_), ובסוף $.
     * תווים שאינם במפה נספרים ב-unknown[0] ומדולגים.
     */
    long[] toIds(String ipa, int[] unknown) {
        List<Long> out = new ArrayList<>();
        int[] pad = idMap.get((int) '_');
        add(out, idMap.get((int) '^'));
        add(out, pad);
        for (int i = 0; i < ipa.length(); ) {
            int cp = ipa.codePointAt(i);
            i += Character.charCount(cp);
            int[] ids = idMap.get(cp);
            if (ids == null) { unknown[0]++; continue; }
            add(out, ids);
            add(out, pad);
        }
        add(out, idMap.get((int) '$'));
        long[] r = new long[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    private static void add(List<Long> out, int[] ids) {
        for (int id : ids) out.add((long) id);
    }

    static String readUtf8(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            String s = new String(bos.toByteArray(), "UTF-8");
            return s.startsWith("﻿") ? s.substring(1) : s;
        } finally {
            in.close();
        }
    }
}
