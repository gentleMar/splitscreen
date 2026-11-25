package local.splitscreen.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

final class GuestReadback implements AutoCloseable {
    private static final int BUFFER_COUNT = 3;
    private final ArrayDeque<Buffer> available = new ArrayDeque<>(BUFFER_COUNT);
    private final ArrayDeque<Buffer> pending = new ArrayDeque<>(BUFFER_COUNT);

    GuestReadback() {
        for (int i = 0; i < BUFFER_COUNT; i++) {
            available.addLast(new Buffer());
        }
    }

    boolean capture(RenderTarget target, SharedFrames frames) {
        if (!publishReady(frames)) {
            return false;
        }
        if (available.isEmpty()) {
            return true;
        }
        int previousBuffer = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        try {
            Buffer buffer = available.removeFirst();
            pending.addLast(buffer);
            return buffer.read(target);
        } finally {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, previousBuffer);
        }
    }

    boolean hasPendingFrames() {
        return !pending.isEmpty();
    }

    boolean publishReady(SharedFrames frames) {
        if (pending.isEmpty()) {
            return true;
        }
        int previousBuffer = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        try {
            Buffer newest = null;
            while (!pending.isEmpty()) {
                Buffer next = pending.getFirst();
                int status = GL32.glClientWaitSync(next.fence, 0, 0);
                if (status == GL32.GL_TIMEOUT_EXPIRED) {
                    break;
                }
                if (status == GL32.GL_WAIT_FAILED) {
                    if (newest != null) {
                        available.addLast(newest);
                    }
                    return false;
                }
                pending.removeFirst();
                GL32.glDeleteSync(next.fence);
                next.fence = 0;
                if (newest != null) {
                    available.addLast(newest);
                }
                newest = next;
            }
            if (newest != null) {
                available.addLast(newest);
                if (!newest.publish(frames)) {
                    return false;
                }
            }
            return true;
        } finally {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, previousBuffer);
        }
    }

    @Override
    public void close() {
        pending.forEach(Buffer::delete);
        available.forEach(Buffer::delete);
    }

    private static final class Buffer {
        private final int name = GL15.glGenBuffers();
        private int capacity;
        private int width;
        private int height;
        private long fence;

        boolean read(RenderTarget target) {
            width = target.width;
            height = target.height;
            int bytes = width * height * 4;
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, name);
            if (bytes > capacity) {
                GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, bytes, GL15.GL_STREAM_READ);
                capacity = bytes;
            }

            int previous = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, target.frameBufferId);
            GL11.glReadPixels(0, 0, width, height, GL12.GL_BGRA, GL11.GL_UNSIGNED_BYTE, 0L);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previous);
            fence = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            GL11.glFlush();
            return fence != 0;
        }

        boolean publish(SharedFrames frames) {
            var frame = frames.beginFrame(width, height);
            if (frame == null) {
                return true;
            }
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, name);
            ByteBuffer pixels = GL30.glMapBufferRange(GL21.GL_PIXEL_PACK_BUFFER, 0, frame.pixels().remaining(), GL30.GL_MAP_READ_BIT);
            if (pixels == null) {
                return false;
            }
            frame.pixels().put(pixels);
            if (!GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER)) {
                return false;
            }
            frames.publish(frame);
            return true;
        }

        void delete() {
            if (fence != 0) {
                GL32.glDeleteSync(fence);
            }
            GL15.glDeleteBuffers(name);
        }
    }
}
