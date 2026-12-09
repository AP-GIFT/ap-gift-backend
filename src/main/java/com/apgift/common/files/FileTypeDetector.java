package com.apgift.common.files;

/**
 * Detects the real type of an upload from its first bytes ("magic numbers"), so a file
 * cannot pretend to be an image just by its name or Content-Type header.
 */
final class FileTypeDetector {

    private FileTypeDetector() {
    }

    /** Returns the detected content type, or null when it is not one of the supported types. */
    static String detect(byte[] head) {
        if (startsWith(head, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) {
            return UploadPolicy.PNG;
        }
        if (startsWith(head, 0xFF, 0xD8, 0xFF)) {
            return UploadPolicy.JPEG;
        }
        if (head.length >= 12 && startsWith(head, 'R', 'I', 'F', 'F')
                && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P') {
            return UploadPolicy.WEBP;
        }
        if (startsWith(head, '%', 'P', 'D', 'F', '-')) {
            return UploadPolicy.PDF;
        }
        return null;
    }

    private static boolean startsWith(byte[] data, int... prefix) {
        if (data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if ((data[i] & 0xFF) != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    static String extension(String contentType) {
        return switch (contentType) {
            case UploadPolicy.PNG -> ".png";
            case UploadPolicy.JPEG -> ".jpg";
            case UploadPolicy.WEBP -> ".webp";
            case UploadPolicy.PDF -> ".pdf";
            default -> ".bin";
        };
    }
}
