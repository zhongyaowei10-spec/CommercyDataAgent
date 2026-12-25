package com.commerce.dataagent.integration.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.regex.Pattern;

/** 单机本地目录实现；所有键都经过白名单与根目录校验，不接收用户文件名。 */
public final class LocalImageStorage implements ImageStorage {

    private static final Pattern OBJECT_KEY = Pattern.compile("^[A-Za-z0-9_-]{1,80}\\.(?:jpg|png|webp)(?:\\.tmp)?$");
    private final Path configuredRoot;

    public LocalImageStorage(String directory) {
        if (directory == null || directory.isBlank()) {
            throw new IllegalArgumentException("图片存储目录不能为空。");
        }
        this.configuredRoot = Path.of(directory).toAbsolutePath().normalize();
    }

    @Override
    public void writeTemporary(String objectKey, byte[] data) throws IOException {
        Path target = resolve(objectKey + ".tmp");
        Files.createDirectories(target.getParent());
        Path root = root();
        requireInsideRoot(target, root);
        Files.write(target, data, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    @Override
    public void promote(String objectKey) throws IOException {
        Path temporary = resolve(objectKey + ".tmp");
        Path destination = resolve(objectKey);
        requireInsideRoot(temporary, root());
        requireInsideRoot(destination, root());
        if (!Files.isRegularFile(temporary)) {
            throw new IOException("临时图片文件不存在。");
        }
        if (Files.exists(destination)) {
            throw new IOException("目标图片文件已存在，拒绝覆盖。");
        }
        try {
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
            throw new IOException("当前文件系统不支持同目录原子重命名。", unsupported);
        }
    }

    @Override
    public byte[] read(String objectKey) throws IOException {
        Path file = resolve(objectKey);
        requireInsideRoot(file, root());
        if (!Files.isRegularFile(file)) {
            throw new IOException("图片文件不存在。");
        }
        requireRealFileInsideRoot(file, root());
        return Files.readAllBytes(file);
    }

    @Override
    public void delete(String objectKey) throws IOException {
        Path file = resolve(objectKey);
        requireInsideRoot(file, root());
        if (Files.exists(file) && !Files.isRegularFile(file)) {
            throw new IOException("图片路径不是普通文件。");
        }
        requireRealFileInsideRoot(file, root());
        Files.deleteIfExists(file);
    }

    @Override
    public boolean exists(String objectKey) {
        try {
            Path file = resolve(objectKey);
            requireInsideRoot(file, root());
            return Files.isRegularFile(file);
        } catch (IOException invalid) {
            return false;
        }
    }

    private Path resolve(String objectKey) throws IOException {
        if (objectKey == null || !OBJECT_KEY.matcher(objectKey).matches()) {
            throw new IOException("图片存储键不合法。");
        }
        Path target = root().resolve(objectKey).normalize();
        if (!target.startsWith(root())) {
            throw new IOException("拒绝根目录之外的图片路径。");
        }
        return target;
    }

    private Path root() throws IOException {
        if (Files.exists(configuredRoot)) {
            Path realRoot = configuredRoot.toRealPath();
            if (!Files.isDirectory(realRoot)) {
                throw new IOException("图片存储目录不是目录。");
            }
            return realRoot;
        }
        return configuredRoot;
    }

    private static void requireRealFileInsideRoot(Path file, Path root) throws IOException {
        if (!Files.exists(file)) {
            return;
        }
        if (Files.isSymbolicLink(file) || !file.toRealPath().normalize().startsWith(root)) {
            throw new IOException("拒绝符号链接逃逸到图片目录之外。");
        }
    }

    private static void requireInsideRoot(Path target, Path root) throws IOException {
        Path parent = target.getParent();
        if (parent == null) {
            throw new IOException("图片路径缺少父目录。");
        }
        if (!target.normalize().startsWith(root)) {
            throw new IOException("拒绝根目录之外的图片路径。");
        }
        if (Files.exists(parent) && !parent.toRealPath().equals(root)) {
            throw new IOException("拒绝符号链接逃逸到图片目录之外。");
        }
    }
}
