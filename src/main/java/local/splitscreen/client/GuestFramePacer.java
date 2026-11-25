package local.splitscreen.client;

import org.lwjgl.glfw.GLFW;

final class GuestFramePacer {
    private final long frequency = GLFW.glfwGetTimerFrequency();
    private long previousStart;

    void awaitNextFrame(SharedFrames frames, int fpsLimit) {
        long now = GLFW.glfwGetTimerValue();
        long interval = frames.hostFrameInterval();
        long pulse = frames.hostFrameTime();
        long deadline = deadline(now, previousStart, pulse, interval, frequency, fpsLimit);

        boolean pending = SplitDisplay.publishCompletedGuestFrames();
        now = GLFW.glfwGetTimerValue();
        while (deadline > now) {
            double seconds = (deadline - now) / (double) frequency;
            // Publish the readback during the frame budget instead of after drawing the next frame.
            GLFW.glfwWaitEventsTimeout(pending ? Math.min(seconds, 0.0015) : seconds);
            if (pending) {
                pending = SplitDisplay.publishCompletedGuestFrames();
            }
            now = GLFW.glfwGetTimerValue();
        }
        previousStart = now;
    }

    static long deadline(long now, long lastStart, long pulse, long interval, long frequency, int fpsLimit) {
        if (lastStart == 0) {
            return now;
        }
        long minimumInterval = fpsLimit > 0 && fpsLimit < 260 ? frequency / fpsLimit : 0;
        if (interval <= 0 || pulse <= 0 || now - pulse > interval * 4 || pulse - now > interval) {
            return lastStart + minimumInterval;
        }

        // Keep starts near the same phase of the host's presentation clock. Limit correction per frame.
        long nominal = lastStart + Math.max(minimumInterval, interval);
        long phase = pulse + interval / 8;
        long nearest = phase + Math.floorDiv(nominal - phase + interval / 2, interval) * interval;
        long correctionLimit = interval / 6;
        return nominal + Math.clamp(nearest - nominal, -correctionLimit, correctionLimit);
    }
}
