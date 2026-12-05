import java.io.*;
import java.util.*;

/**
 * Công cụ nhỏ đọc heap dump (.hprof) để tìm "đường giữ tham chiếu" (path to GC roots) của các mảng byte[] có
 * độ dài cho trước, không cần Eclipse MAT/VisualVM.
 * Chạy: java -Xmx3g docs/diag/HprofPath.java docs/diag/leak.hprof 1048576
 * Lần lượt tìm ai đang tham chiếu tới các mảng đó, rồi ai tham chiếu tới đối tượng đó..., đến khi gặp GC root
 * hoặc trường static của một lớp.
 */
public class HprofPath {
    static int idSize;
    static final Map<Long, String> strings = new HashMap<>();
    static final Map<Long, String> classNames = new HashMap<>();
    static final Map<Long, Long> superOf = new HashMap<>();
    static final Map<Long, long[]> fieldNames = new HashMap<>();   // tên trường instance theo thứ tự
    static final Map<Long, byte[]> fieldTypes = new HashMap<>();
    static final Map<Long, String> objClass = new HashMap<>();      // id đối tượng tìm thấy -> tên lớp

    public static void main(String[] a) throws IOException {
        File f = new File(a[0]);
        int len = Integer.parseInt(a[1]);
        Set<Long> targets = new HashSet<>();
        long[] total = {0};
        scan(f, true, (kind, id, cls, refs, fieldIdx) -> {}, targets, len, total);
        System.out.printf("Mảng byte[%d]: %d cái, tổng %,d byte (%.0f MB)%n", len, targets.size(), total[0], total[0] / 1048576.0);
        Set<Long> cur = targets;
        for (int level = 1; level <= 5 && !cur.isEmpty(); level++) {
            Set<Long> want = cur;
            Map<Long, String> found = new LinkedHashMap<>();
            List<String> roots = new ArrayList<>();
            scan(f, false, (kind, id, cls, ref, field) -> {
                if (!want.contains(ref)) return;
                if (kind.startsWith("ROOT")) roots.add(kind);
                else if (kind.equals("STATIC")) roots.add("trường static " + classNames.get(cls) + "." + field);
                else found.putIfAbsent(id, (kind.equals("ARRAY") ? classNames.getOrDefault(cls, "?") : classNames.getOrDefault(cls, "?") + (field != null ? " (trường " + field + ")" : "")));
            }, null, 0, null);
            Map<String, Integer> byType = new TreeMap<>();
            found.values().forEach(v -> byType.merge(v, 1, Integer::sum));
            System.out.println("Mức " + level + " – được giữ bởi: " + byType + (roots.isEmpty() ? "" : "  GC root/static: " + new TreeSet<>(roots)));
            if (!roots.isEmpty() || found.size() > 50) break;
            cur = found.keySet();
        }
    }

    interface Sink { void ref(String kind, long id, long cls, long ref, String field); }

    static long readId(DataInputStream in) throws IOException { return idSize == 8 ? in.readLong() : in.readInt() & 0xffffffffL; }

    static int typeSize(int t) {
        return switch (t) { case 2 -> idSize; case 4, 8 -> 1; case 5, 9 -> 2; case 6, 10 -> 4; case 7, 11 -> 8; default -> throw new IllegalStateException("type " + t); };
    }

    static void scan(File f, boolean first, Sink sink, Set<Long> targets, int len, long[] total) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f), 1 << 20))) {
            while (in.readByte() != 0) { }
            idSize = in.readInt();
            in.readLong();
            while (true) {
                int tag;
                try { tag = in.readUnsignedByte(); } catch (EOFException e) { return; }
                in.readInt();
                long length = in.readInt() & 0xffffffffL;
                if (tag == 0x01 && first) {
                    long id = readId(in);
                    byte[] b = new byte[(int) (length - idSize)];
                    in.readFully(b);
                    strings.put(id, new String(b, "UTF-8"));
                } else if (tag == 0x02 && first) {
                    in.readInt(); long cid = readId(in); in.readInt(); long nid = readId(in);
                    classNames.put(cid, strings.getOrDefault(nid, "?").replace('/', '.'));
                } else if (tag == 0x0C || tag == 0x1C) {
                    heap(in, length, first, sink, targets, len, total);
                } else {
                    in.skipNBytes(length);
                }
            }
        }
    }

    static void heap(DataInputStream in, long length, boolean first, Sink sink, Set<Long> targets, int len, long[] total) throws IOException {
        long end = length;
        CountingIn c = new CountingIn(in);
        while (c.read < end) {
            int sub = c.u1();
            switch (sub) {
                case 0xFF -> rootRef(c, sink, "ROOT_UNKNOWN", 0);
                case 0x01 -> { long id = c.id(); c.id(); if (!first) sink.ref("ROOT_JNI_GLOBAL", 0, 0, id, null); }
                case 0x02 -> rootRef(c, sink, "ROOT_JNI_LOCAL", 8);
                case 0x03 -> rootRef(c, sink, "ROOT_JAVA_FRAME (biến cục bộ của luồng đang chạy)", 8);
                case 0x04 -> rootRef(c, sink, "ROOT_NATIVE_STACK", 4);
                case 0x05 -> rootRef(c, sink, "ROOT_STICKY_CLASS", 0);
                case 0x06 -> rootRef(c, sink, "ROOT_THREAD_BLOCK", 4);
                case 0x07 -> rootRef(c, sink, "ROOT_MONITOR_USED", 0);
                case 0x08 -> rootRef(c, sink, "ROOT_THREAD_OBJ", 8);
                case 0x20 -> classDump(c, first, sink);
                case 0x21 -> {
                    long id = c.id(); c.u4(); long cls = c.id(); int n = c.u4();
                    byte[] data = c.bytes(n);
                    if (!first) instanceRefs(id, cls, data, sink);
                }
                case 0x22 -> {
                    long id = c.id(); c.u4(); int n = c.u4(); long cls = c.id();
                    for (int i = 0; i < n; i++) { long r = c.id(); if (!first && r != 0) sink.ref("ARRAY", id, cls, r, null); }
                }
                case 0x23 -> {
                    long id = c.id(); c.u4(); int n = c.u4(); int t = c.u1();
                    c.skip((long) n * typeSize(t));
                    if (first && t == 8 && n == len) { targets.add(id); total[0] += n; }
                }
                default -> throw new IllegalStateException("sub-tag " + Integer.toHexString(sub));
            }
        }
    }

    static void rootRef(CountingIn c, Sink sink, String kind, int extra) throws IOException {
        long id = c.id(); c.skip(extra); sink.ref(kind, 0, 0, id, null);
    }

    static void classDump(CountingIn c, boolean first, Sink sink) throws IOException {
        long cid = c.id(); c.u4(); long sup = c.id();
        for (int i = 0; i < 5; i++) c.id();
        c.u4();
        int cp = c.u2();
        for (int i = 0; i < cp; i++) { c.u2(); int t = c.u1(); c.skip(typeSize(t)); }
        int st = c.u2();
        for (int i = 0; i < st; i++) {
            long name = c.id(); int t = c.u1();
            if (t == 2) { long r = c.id(); if (!first && r != 0) sink.ref("STATIC", 0, cid, r, strings.get(name)); }
            else c.skip(typeSize(t));
        }
        int nf = c.u2();
        long[] names = new long[nf]; byte[] types = new byte[nf];
        for (int i = 0; i < nf; i++) { names[i] = c.id(); types[i] = (byte) c.u1(); }
        if (first) { superOf.put(cid, sup); fieldNames.put(cid, names); fieldTypes.put(cid, types); }
    }

    static void instanceRefs(long id, long cls, byte[] data, Sink sink) {
        int off = 0;
        for (long k = cls; k != 0 && fieldTypes.containsKey(k); k = superOf.getOrDefault(k, 0L)) {
            byte[] types = fieldTypes.get(k); long[] names = fieldNames.get(k);
            for (int i = 0; i < types.length; i++) {
                int sz = typeSize(types[i]);
                if (types[i] == 2) {
                    long r = 0;
                    for (int b = 0; b < idSize; b++) r = (r << 8) | (data[off + b] & 0xff);
                    if (r != 0) sink.ref("INSTANCE", id, cls, r, strings.get(names[i]));
                }
                off += sz;
            }
        }
    }

    static final class CountingIn {
        final DataInputStream in; long read;
        CountingIn(DataInputStream in) { this.in = in; }
        int u1() throws IOException { read += 1; return in.readUnsignedByte(); }
        int u2() throws IOException { read += 2; return in.readUnsignedShort(); }
        int u4() throws IOException { read += 4; return in.readInt(); }
        long id() throws IOException { read += idSize; return readId(in); }
        byte[] bytes(int n) throws IOException { read += n; byte[] b = new byte[n]; in.readFully(b); return b; }
        void skip(long n) throws IOException { read += n; in.skipNBytes(n); }
    }
}
