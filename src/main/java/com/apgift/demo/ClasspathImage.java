package com.apgift.demo;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.multipart.MultipartFile;

/** A bundled demo image presented as an upload, so it goes through the normal validated upload path. */
final class ClasspathImage implements MultipartFile {

    static final String FILE_PREFIX = "apgift-demo-";

    private final String fileName;
    private final byte[] bytes;

    private ClasspathImage(String fileName, byte[] bytes) {
        this.fileName = fileName;
        this.bytes = bytes;
    }

    /** Loads demo/images/apgift-demo-{key}.webp from the classpath. */
    static ClasspathImage load(String key) {
        String name = FILE_PREFIX + key + ".webp";
        try (InputStream in = new ClassPathResource("demo/images/" + name).getInputStream()) {
            return new ClasspathImage(name, in.readAllBytes());
        } catch (IOException ex) {
            throw new IllegalStateException("Demo image missing from the build: " + name, ex);
        }
    }

    @Override
    public String getName() {
        return "file";
    }

    @Override
    public String getOriginalFilename() {
        return fileName;
    }

    @Override
    public String getContentType() {
        return "image/webp";
    }

    @Override
    public boolean isEmpty() {
        return bytes.length == 0;
    }

    @Override
    public long getSize() {
        return bytes.length;
    }

    @Override
    public byte[] getBytes() {
        return bytes.clone();
    }

    @Override
    public InputStream getInputStream() {
        return new ByteArrayInputStream(bytes);
    }

    @Override
    public void transferTo(File dest) {
        throw new UnsupportedOperationException("Demo images are read from the classpath only.");
    }
}
