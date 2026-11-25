package local.splitscreen.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import local.splitscreen.SplitScreen;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;

public final class SplitDisplay {
    private static final String OFFSCREEN_PATH = System.getProperty("splitscreen.guest.frames");
    private static SplitDisplay host;
    private static SharedFrames guestFrames;
    private static GuestReadback guestReadback;
    private static GuestFramePacer guestPacer;
    private static boolean synchronousReadback;
    private static int guestSize;

    private final SharedFrames frames;
    private int uploadedFrame;
    private int texture;
    private int framebuffer;
    private int textureWidth;
    private int textureHeight;
    private int requestedWidth;
    private int requestedHeight;
    private long lastHostPresentation;
    private long hostInterval;

    private SplitDisplay(SharedFrames frames) {
        this.frames = frames;
    }

    static SplitDisplay create(Path path) throws IOException {
        return new SplitDisplay(SharedFrames.create(path));
    }

    void start(Minecraft minecraft) {
        host = this;
        minecraft.resizeDisplay();
    }

    void stop(Minecraft minecraft) {
        if (host != this) {
            return;
        }
        host = null;
        if (framebuffer != 0) {
            GL30.glDeleteFramebuffers(framebuffer);
            GL11.glDeleteTextures(texture);
        }
        minecraft.resizeDisplay();
    }

    static void prepareGuest() throws IOException {
        guestFrames = SharedFrames.open(Path.of(OFFSCREEN_PATH));
    }

    static void updateGuestSize(Minecraft minecraft) {
        int requested = guestFrames.requestedSize();
        if (requested != 0 && requested != guestSize) {
            guestSize = requested;
            minecraft.resizeDisplay();
        }
    }

    public static boolean isOffscreenGuest() {
        return OFFSCREEN_PATH != null;
    }

    public static void closeGuestReadback() {
        if (guestReadback != null) {
            guestReadback.close();
            guestReadback = null;
        }
    }

    public static void paceGuest(int fpsLimit) {
        if (guestPacer == null) {
            guestPacer = new GuestFramePacer();
        }
        guestPacer.awaitNextFrame(guestFrames, fpsLimit);
    }

    public static boolean hasGuestFrameTransport() {
        return guestFrames != null;
    }

    static boolean publishCompletedGuestFrames() {
        if (guestReadback == null || !guestReadback.hasPendingFrames()) {
            return false;
        }
        if (!guestReadback.publishReady(guestFrames)) {
            fallBackToSynchronousReadback();
            return false;
        }
        return guestReadback.hasPendingFrames();
    }

    public static int viewportWidth(int fullWidth) {
        if (host != null) {
            return Math.max(1, fullWidth / 2);
        }
        return guestSize == 0 ? fullWidth : SharedFrames.widthOf(guestSize);
    }

    public static int viewportHeight(int fullHeight) {
        return guestSize == 0 ? fullHeight : SharedFrames.heightOf(guestSize);
    }

    public static void present(RenderTarget target, int width, int height, int fullWidth) {
        if (isOffscreenGuest()) {
            if (guestFrames != null && SharedFrames.supports(target.width, target.height)) {
                capture(target);
            }
            return;
        }
        target.blitToScreen(width, height);
        if (host != null && fullWidth > width) {
            host.drawGuest(width, fullWidth, height);
        }
    }

    private static void capture(RenderTarget target) {
        if (!synchronousReadback && GL.getCapabilities().OpenGL32) {
            if (guestReadback == null) {
                guestReadback = new GuestReadback();
            }
            if (guestReadback.capture(target, guestFrames)) {
                return;
            }
            fallBackToSynchronousReadback();
        }

        var frame = guestFrames.beginFrame(target.width, target.height);
        if (frame == null) {
            return;
        }
        int previous = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previousBuffer = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, target.frameBufferId);
        GL11.glReadPixels(0, 0, target.width, target.height, GL12.GL_BGRA, GL11.GL_UNSIGNED_BYTE, frame.pixels());
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previous);
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, previousBuffer);
        guestFrames.publish(frame);
    }

    private static void fallBackToSynchronousReadback() {
        closeGuestReadback();
        synchronousReadback = true;
        SplitScreen.LOGGER.warn("Split screen: asynchronous pixel readback failed; using synchronous readback");
    }

    private void drawGuest(int left, int right, int height) {
        long now = GLFW.glfwGetTimerValue();
        if (lastHostPresentation != 0) {
            long sample = now - lastHostPresentation;
            if (hostInterval == 0 || sample < hostInterval * 2) {
                hostInterval = hostInterval == 0 ? sample : hostInterval + (sample - hostInterval) / 8;
            } else {
                hostInterval += hostInterval / 8;
            }
        }
        lastHostPresentation = now;
        frames.recordHostFrame(now, hostInterval);
        int width = right - left;
        if (width != requestedWidth || height != requestedHeight) {
            requestedWidth = width;
            requestedHeight = height;
            double scale = Math.min(1.0, Math.min((double) SharedFrames.MAX_WIDTH / width,
                    (double) SharedFrames.MAX_HEIGHT / height));
            scale = Math.min(scale, Math.sqrt(SharedFrames.MAX_PIXELS / ((double) width * height)));
            frames.requestSize(Math.max(1, (int) (width * scale)), Math.max(1, (int) (height * scale)));
        }

        int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        var frame = frames.acquireLatestAfter(uploadedFrame);
        if (framebuffer == 0 || frame != null) {
            try {
                updateTexture(frame);
            } finally {
                if (frame != null) {
                    frames.releaseRead();
                }
            }
        }
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer);
        GL30.glBlitFramebuffer(0, 0, textureWidth, textureHeight, left, 0, right, height,
                GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
    }

    private void updateTexture(SharedFrames.Frame frame) {
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int previousBuffer = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
        try {
            if (framebuffer == 0) {
                framebuffer = GL30.glGenFramebuffers();
                texture = GL11.glGenTextures();
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer);
                GL30.glFramebufferTexture2D(GL30.GL_READ_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
            } else {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            }
            if (frame != null) {
                upload(frame.width(), frame.height(), frame.pixels());
                uploadedFrame = frame.sequence();
            } else {
                try (var stack = MemoryStack.stackPush()) {
                    upload(1, 1, stack.malloc(4).putInt(0, 0xff191919));
                }
            }
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, previousBuffer);
        }
    }

    private void upload(int width, int height, ByteBuffer pixels) {
        if (width != textureWidth || height != textureHeight) {
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0, GL12.GL_BGRA,
                    GL11.GL_UNSIGNED_BYTE, pixels);
            textureWidth = width;
            textureHeight = height;
        } else {
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, width, height, GL12.GL_BGRA,
                    GL11.GL_UNSIGNED_BYTE, pixels);
        }
    }
}
