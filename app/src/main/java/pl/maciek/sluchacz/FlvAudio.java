package pl.maciek.sluchacz;

import java.io.*;

/** Czyta strumień FLV, wyrzuca obraz bez dekodowania i oddaje ramki dźwięku AAC (ADTS). */
final class FlvAudio {
    private final DataInputStream in;
    private static final int[] RATES = {96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350};
    private int profile, rate = -1, channels;
    /** Długość jednej ramki w milisekundach. */
    int seconds1000() { return rate < 0 ? 0 : 1_024_000 / RATES[rate]; }

    FlvAudio(InputStream raw) throws IOException {
        in = new DataInputStream(new BufferedInputStream(raw, 32768));
        byte[] h = new byte[9];
        in.readFully(h);
        if (h[0] != 'F' || h[1] != 'L' || h[2] != 'V') throw new IOException("to nie jest FLV");
        skip((((h[5] & 255) << 24) | ((h[6] & 255) << 16) | ((h[7] & 255) << 8) | (h[8] & 255)) - 9 + 4);
        State.bytes.addAndGet(13);
    }
    private void skip(int n) throws IOException {
        while (n > 0) { int k = in.skipBytes(n); if (k <= 0) { in.readByte(); k = 1; } n -= k; }
    }
    int config() { return rate < 0 ? -1 : profile << 8 | rate << 4 | channels; }

    /** Następna ramka; EOFException, gdy strumień się skończył. */
    byte[] next() throws IOException {
        int skipped = 0;
        long until = System.nanoTime() + 6_500_000_000L; // sam obraz bez dźwięku to też awaria źródła
        while (true) {
            if (System.nanoTime() > until) throw new IOException("źródło nie dało dźwięku na czas");
            int type = in.readUnsignedByte() & 31;
            int size = in.readUnsignedByte() << 16 | in.readUnsignedShort();
            skip(7);
            State.bytes.addAndGet(size + 15);
            if (type != 8 || size < 2) {
                if (type == 9) State.sawVideo = true;
                skip(size + 4);
                if ((skipped += size) > 6_000_000) throw new IOException("brak dźwięku w strumieniu");
                continue;
            }
            int fmt = in.readUnsignedByte() >> 4, kind = in.readUnsignedByte();
            if (fmt != 10) throw new IOException("nieobsługiwany dźwięk: " + fmt);
            int n = size - 2;
            if (kind == 0) { byte[] c = new byte[n]; in.readFully(c); skip(4); if (n >= 2) parse(c); continue; }
            if (rate < 0 || n == 0 || n + 7 > 8191) { skip(n + 4); continue; }
            byte[] f = new byte[n + 7];
            int len = n + 7;
            f[0] = (byte) 0xFF; f[1] = (byte) 0xF1;
            f[2] = (byte) (profile << 6 | rate << 2 | channels >> 2);
            f[3] = (byte) ((channels & 3) << 6 | len >> 11);
            f[4] = (byte) (len >> 3);
            f[5] = (byte) ((len & 7) << 5 | 31);
            f[6] = (byte) 0xFC;
            in.readFully(f, 7, n); skip(4);
            return f;
        }
    }
    private void parse(byte[] c) throws IOException {
        int v = (c[0] & 255) << 8 | (c[1] & 255);
        int aot = v >> 11, r = v >> 7 & 15, ch = v >> 3 & 15;
        if (aot == 5 || aot == 29) aot = 2; // HE-AAC: rdzeń to zwykłe AAC-LC
        if (aot < 1 || aot > 4 || r > 12 || ch < 1 || ch > 7) throw new IOException("nietypowy AAC " + v);
        profile = aot - 1; rate = r; channels = ch;
    }
}
