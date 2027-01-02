package com.carservice.storage;

import com.carservice.common.web.SentFile;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.Optional;

/**
 * How large a picture says it is. Reads only the header and decodes nothing, because a small file can unfold to
 * gigabytes.
 */
public record PictureSize(int width, int height) {

    private static final int PNG_SIGNATURE_AND_LENGTH = 12;
    private static final int PNG_HEADER = 0x49484452;

    /** Empty if there is no header that can be read. */
    public static Optional<PictureSize> of(SentFile picture, FileType type) {
        try (var content = new DataInputStream(new BufferedInputStream(picture.open()))) {
            PictureSize size = type == FileType.PNG ? ofPng(content) : ofJpeg(content);
            return size.width > 0 && size.height > 0 ? Optional.of(size) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private static PictureSize ofPng(DataInputStream content) throws IOException {
        content.skipNBytes(PNG_SIGNATURE_AND_LENGTH);
        if (content.readInt() != PNG_HEADER) {
            throw new IOException("The first part is not the header");
        }
        return new PictureSize(content.readInt(), content.readInt());
    }

    /** Skips from part to part until the one that begins a frame. A preview inside another part is skipped with it. */
    private static PictureSize ofJpeg(DataInputStream content) throws IOException {
        content.skipNBytes(2);
        while (true) {
            int marker = nextMarker(content);
            int length = content.readUnsignedShort();
            if (isFrame(marker)) {
                content.skipNBytes(1);
                int height = content.readUnsignedShort();
                return new PictureSize(content.readUnsignedShort(), height);
            }
            content.skipNBytes(length - 2L);
        }
    }

    private static int nextMarker(DataInputStream content) throws IOException {
        if (content.readUnsignedByte() != 0xFF) {
            throw new IOException("A part does not begin with a marker");
        }
        int marker = content.readUnsignedByte();
        while (marker == 0xFF) {
            marker = content.readUnsignedByte();
        }
        return marker;
    }

    /** The other three in this range are tables. */
    private static boolean isFrame(int marker) {
        return marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
    }
}
