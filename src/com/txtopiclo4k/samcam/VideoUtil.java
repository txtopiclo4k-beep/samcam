package com.txtopiclo4k.samcam;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;

public class VideoUtil {

    public static boolean changeSpeed(File in, File out, float timeScale) {
        MediaExtractor extractor = null;
        MediaMuxer muxer = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(in.getAbsolutePath());
            int videoTrack = -1;
            MediaFormat fmt = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    videoTrack = i;
                    fmt = f;
                    break;
                }
            }
            if (videoTrack < 0 || fmt == null) return false;
            extractor.selectTrack(videoTrack);

            out.getParentFile().mkdirs();
            muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outTrack = muxer.addTrack(fmt);
            muxer.start();

            int maxSize = 2 * 1024 * 1024;
            try {
                Integer ms = fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE);
                if (ms != null && ms > 0 && ms > maxSize) maxSize = ms;
            } catch (Exception ignored) {
            }
            ByteBuffer buf = ByteBuffer.allocate(maxSize);
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            long lastPts = 0;
            while (true) {
                buf.clear();
                int size = extractor.readSampleData(buf, 0);
                if (size < 0) break;
                long pts = extractor.getSampleTime();
                long newPts = (long) (pts * timeScale);
                if (newPts <= lastPts) newPts = lastPts + 1;
                lastPts = newPts;
                int flags = 0;
                if ((extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    flags |= MediaCodec.BUFFER_FLAG_KEY_FRAME;
                }
                bi.set(0, size, newPts, flags);
                muxer.writeSampleData(outTrack, buf, bi);
                if (!extractor.advance()) break;
            }
            try {
                muxer.stop();
            } catch (Exception e) {
                return false;
            }
            return out.length() > 0;
        } catch (Throwable t) {
            return false;
        } finally {
            try {
                if (muxer != null) muxer.release();
            } catch (Exception ignored) {
            }
            try {
                if (extractor != null) extractor.release();
            } catch (Exception ignored) {
            }
        }
    }
}
