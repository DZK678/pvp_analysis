package dev.pvpanalysis.core.storage;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Predicate;

/** Reads a UTF-8 file from the last line to the first, so recent history is found without a full scan. */
final class ReverseLines {
    private static final int CHUNK = 64 * 1024;

    private ReverseLines() {
    }

    /** @param visitor returns false to stop */
    static void read(Path file, Predicate<String> visitor) throws IOException {
        if (!Files.exists(file)) return;
        try (RandomAccessFile in = new RandomAccessFile(file.toFile(), "r")) {
            long position = in.length();
            ByteArrayOutputStream reversed = new ByteArrayOutputStream();
            byte[] buffer = new byte[CHUNK];
            while (position > 0) {
                int size = (int) Math.min(CHUNK, position);
                position -= size;
                in.seek(position);
                in.readFully(buffer, 0, size);
                for (int i = size - 1; i >= 0; i--) {
                    if (buffer[i] == '\n') {
                        if (!emit(reversed, visitor)) return;
                    } else {
                        reversed.write(buffer[i]);
                    }
                }
            }
            emit(reversed, visitor);
        }
    }

    private static boolean emit(ByteArrayOutputStream reversed, Predicate<String> visitor) {
        if (reversed.size() == 0) return true;
        byte[] bytes = reversed.toByteArray();
        reversed.reset();
        for (int i = 0, j = bytes.length - 1; i < j; i++, j--) {
            byte t = bytes[i];
            bytes[i] = bytes[j];
            bytes[j] = t;
        }
        return visitor.test(new String(bytes, StandardCharsets.UTF_8));
    }
}
