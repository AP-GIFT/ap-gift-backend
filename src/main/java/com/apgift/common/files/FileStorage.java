package com.apgift.common.files;

import java.io.IOException;
import java.io.InputStream;

/**
 * Where file bytes live. The default adapter writes to a local folder; a cloud storage
 * adapter (pending media storage decision) can replace it without changing callers.
 */
public interface FileStorage {

    /** Stores the bytes under the given generated key. */
    void write(String storageKey, InputStream content) throws IOException;

    /** Opens the stored bytes. */
    InputStream read(String storageKey) throws IOException;

    /** Removes the bytes; missing files are ignored. */
    void delete(String storageKey) throws IOException;
}
