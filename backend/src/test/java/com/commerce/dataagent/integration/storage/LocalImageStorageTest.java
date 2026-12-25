package com.commerce.dataagent.integration.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 验证本地存储的白名单键、根目录逃逸拒绝与跨实例持久读取。 */
class LocalImageStorageTest {

    @TempDir Path root;

    @Test
    void temporaryWritePromoteReadAndDeleteStayInsideRoot() throws Exception {
        LocalImageStorage storage = new LocalImageStorage(root.toString());
        byte[] data = "image-bytes".getBytes();
        storage.writeTemporary("asset-1.jpg", data);
        assertTrue(Files.exists(root.resolve("asset-1.jpg.tmp")));

        storage.promote("asset-1.jpg");

        assertFalse(Files.exists(root.resolve("asset-1.jpg.tmp")));
        assertArrayEquals(data, new LocalImageStorage(root.toString()).read("asset-1.jpg"));
        storage.delete("asset-1.jpg");
        assertFalse(storage.exists("asset-1.jpg"));
    }

    @Test
    void traversalAndAbsoluteKeysAreRejected() {
        LocalImageStorage storage = new LocalImageStorage(root.toString());

        assertThrows(IOException.class, () -> storage.writeTemporary("../escape.jpg", new byte[]{1}));
        assertThrows(IOException.class, () -> storage.read("/etc/passwd"));
        assertThrows(IOException.class, () -> storage.writeTemporary("asset.PNG", new byte[]{1}));
    }

    @Test
    void symbolicLinkEscapeIsRejected() throws Exception {
        Path outside = Files.createTempFile("outside-media", ".jpg");
        Files.write(outside, new byte[]{7, 8, 9});
        try {
            Files.createSymbolicLink(root.resolve("linked.jpg"), outside);
        } catch (IOException | UnsupportedOperationException unsupported) {
            Assumptions.abort("当前环境不允许创建符号链接，跳过逃逸用例。");
        }
        LocalImageStorage storage = new LocalImageStorage(root.toString());

        assertThrows(IOException.class, () -> storage.read("linked.jpg"));
        assertThrows(IOException.class, () -> storage.delete("linked.jpg"));
    }

    @Test
    void promotionNeverOverwritesAnExistingImage() throws Exception {
        LocalImageStorage storage = new LocalImageStorage(root.toString());
        storage.writeTemporary("asset-2.png", new byte[]{1});
        Files.write(root.resolve("asset-2.png"), new byte[]{9});

        assertThrows(IOException.class, () -> storage.promote("asset-2.png"));
        assertArrayEquals(new byte[]{9}, storage.read("asset-2.png"));
    }
}
