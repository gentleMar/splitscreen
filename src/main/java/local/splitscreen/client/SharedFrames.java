package local.splitscreen.client;

import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

final class SharedFrames {
    static final int MAX_WIDTH = 4096;
    static final int MAX_HEIGHT = 4320;
    static final int MAX_PIXELS = 3840 * 2160;
    private static final int BYTES_PER_FRAME = MAX_PIXELS * 4;
    private static final int REQUESTED_SIZE = 0;
    private static final int ACTIVE_FRAME = 4;
    private static final int FRAME_SIZES = 8;
    private static final int READING_SLOT = 16;
    private static final int VERSION = 24;
    private static final int HOST_FRAME_TIME = 32;
    private static final int HOST_FRAME_INTERVAL = 40;
    private static final int TRANSPORT_VERSION = 3;
    private static final int PIXELS = 64;
    private static final long FILE_SIZE = PIXELS + 2L * BYTES_PER_FRAME;
    private static final VarHandle WORD = MethodHandles.byteBufferViewVarHandle(int[].class, ByteOrder.nativeOrder());
    private static final VarHandle LONG = MethodHandles.byteBufferViewVarHandle(long[].class, ByteOrder.nativeOrder());

    private final ByteBuffer memory;
    private int lastPublished;

    private SharedFrames(ByteBuffer memory) {
        this.memory = memory;
    }

    static SharedFrames create(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        try (var file = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            var frames = new SharedFrames(file.map(FileChannel.MapMode.READ_WRITE, 0, FILE_SIZE));
            frames.store(REQUESTED_SIZE, 0);
            frames.store(ACTIVE_FRAME, 0);
            frames.store(READING_SLOT, 0);
            frames.recordHostFrame(0, 0);
            frames.store(VERSION, TRANSPORT_VERSION);
            return frames;
        }
    }

    static SharedFrames open(Path path) throws IOException {
        try (var file = FileChannel.open(path, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            if (file.size() != FILE_SIZE) {
                throw new IOException("Invalid split screen frame buffer size");
            }
            var frames = new SharedFrames(file.map(FileChannel.MapMode.READ_WRITE, 0, FILE_SIZE));
            if (frames.load(VERSION) != TRANSPORT_VERSION) {
                throw new IOException("Split screen host and guest use different frame buffer versions");
            }
            return frames;
        }
    }

    void requestSize(int width, int height) {
        store(REQUESTED_SIZE, pack(width, height));
    }

    int requestedSize() {
        return load(REQUESTED_SIZE);
    }

    void recordHostFrame(long time, long interval) {
        LONG.setVolatile(memory, HOST_FRAME_INTERVAL, interval);
        LONG.setVolatile(memory, HOST_FRAME_TIME, time);
    }

    long hostFrameTime() {
        return (long) LONG.getVolatile(memory, HOST_FRAME_TIME);
    }

    long hostFrameInterval() {
        return (long) LONG.getVolatile(memory, HOST_FRAME_INTERVAL);
    }

    Frame beginFrame(int width, int height) {
        int sequence = lastPublished + 1;
        if (sequence == 0) {
            sequence = 2;
        }
        if (load(READING_SLOT) == (sequence & 1) + 1) {
            return null;
        }
        return frame(sequence, width, height);
    }

    void publish(Frame frame) {
        int slot = frame.sequence & 1;
        store(FRAME_SIZES + slot * Integer.BYTES, pack(frame.width, frame.height));
        store(ACTIVE_FRAME, frame.sequence);
        lastPublished = frame.sequence;
    }

    Frame acquireLatestAfter(int previous) {
        int sequence = load(ACTIVE_FRAME);
        if (sequence == 0 || sequence == previous) {
            return null;
        }
        int slot = sequence & 1;
        // The second read rejects a frame that changed before the host pinned its slot.
        store(READING_SLOT, slot + 1);
        if (load(ACTIVE_FRAME) != sequence) {
            releaseRead();
            return null;
        }
        int size = load(FRAME_SIZES + slot * Integer.BYTES);
        int width = widthOf(size);
        int height = heightOf(size);
        if (!supports(width, height)) {
            releaseRead();
            return null;
        }
        return frame(sequence, width, height);
    }

    static boolean supports(int width, int height) {
        return width > 0 && width <= MAX_WIDTH && height > 0 && height <= MAX_HEIGHT && width * height <= MAX_PIXELS;
    }

    void releaseRead() {
        store(READING_SLOT, 0);
    }

    static int widthOf(int size) {
        return size >>> 16;
    }

    static int heightOf(int size) {
        return size & 0xffff;
    }

    private Frame frame(int sequence, int width, int height) {
        return new Frame(sequence, width, height, memory.slice(PIXELS + (sequence & 1) * BYTES_PER_FRAME,
                width * height * 4));
    }

    private static int pack(int width, int height) {
        return (width << 16) | height;
    }

    private int load(int offset) {
        return (int) WORD.getVolatile(memory, offset);
    }

    private void store(int offset, int value) {
        WORD.setVolatile(memory, offset, value);
    }

    record Frame(int sequence, int width, int height, ByteBuffer pixels) {}
}
