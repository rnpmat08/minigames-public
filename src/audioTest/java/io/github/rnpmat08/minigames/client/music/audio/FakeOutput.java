package io.github.rnpmat08.minigames.client.music.audio;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.sounds.AudioStream;

/** Silent output double that reads streams the way Minecraft's channel does, under test control. */
final class FakeOutput implements AudioOutput {
    final List<FakeHandle> started = new ArrayList<>();
    boolean reject;

    @Override
    public Handle start(AudioStream stream, float gain) {
        if (reject) return null;
        FakeHandle handle = new FakeHandle(stream, gain);
        started.add(handle);
        return handle;
    }

    FakeHandle last() {
        return started.getLast();
    }

    long activeCount() {
        return started.stream().filter(FakeHandle::active).count();
    }

    static final class FakeHandle implements Handle {
        final AudioStream stream;
        float gain;
        boolean stopped;
        boolean drained;
        boolean lost;
        long bytesRead;

        FakeHandle(AudioStream stream, float gain) {
            this.stream = stream;
            this.gain = gain;
        }

        /** Reads {@code seconds} one-second buffers, as Minecraft does at attach (four) and per refill (one). */
        ByteBuffer pump(int seconds) throws java.io.IOException {
            var format = stream.getFormat();
            int second = (int) format.getSampleRate() * format.getChannels() * 2;
            ByteBuffer last = null;
            for (int i = 0; i < seconds; i++) {
                last = stream.read(second);
                bytesRead += last.remaining();
                if (!last.hasRemaining()) {
                    drained = true;
                    break;
                }
            }
            return last;
        }

        void pumpToEnd() throws java.io.IOException {
            while (!drained) pump(1);
        }

        @Override
        public boolean active() {
            return !stopped && !drained && !lost;
        }

        @Override
        public void setGain(float gain) {
            this.gain = gain;
        }

        @Override
        public void stop() {
            stopped = true;
        }
    }
}
