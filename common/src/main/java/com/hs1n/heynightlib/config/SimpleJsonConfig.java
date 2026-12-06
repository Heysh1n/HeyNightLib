package com.hs1n.heynightlib.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.hs1n.heynightlib.HeyNightLib;
import com.hs1n.heynightlib.util.PathSecurity;
import dev.architectury.platform.Platform;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.function.Supplier;

public class SimpleJsonConfig<T> {
    private static final Gson DEFAULT_GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private final Path baseDir;
    private final Path filePath;
    private final Class<T> configClass;
    private final Supplier<T> defaultFactory;
    private final Gson gson;
    private T instance;

    public SimpleJsonConfig(String fileName, Class<T> configClass, Supplier<T> defaultFactory) {
        this(fileName, configClass, defaultFactory, DEFAULT_GSON);
    }

    public SimpleJsonConfig(String fileName, Class<T> configClass, Supplier<T> defaultFactory, Gson gson) {
        Objects.requireNonNull(fileName, "fileName");
        String baseName = fileName.endsWith(".json")
                ? fileName.substring(0, fileName.length() - ".json".length())
                : fileName;
        PathSecurity.requireSafeName(baseName, "config file name");
        this.baseDir = resolveConfigDir();
        this.filePath = PathSecurity.resolveSafeChild(this.baseDir, baseName, ".json");
        this.configClass = Objects.requireNonNull(configClass, "configClass");
        this.defaultFactory = Objects.requireNonNull(defaultFactory, "defaultFactory");
        this.gson = Objects.requireNonNull(gson, "gson");
    }

    private static Path resolveConfigDir() {
        try {
            return Platform.getConfigFolder().toAbsolutePath().normalize();
        } catch (AssertionError | LinkageError ignored) {
            return Path.of("config").toAbsolutePath().normalize();
        }
    }

    public T get() {
        if (instance == null) {
            load();
        }
        return instance;
    }

    public T reload() {
        return load();
    }

    public T load() {
        Path safeFile = PathSecurity.assertWithinDirectory(baseDir, filePath);
        if (!Files.exists(safeFile)) {
            instance = defaultFactory.get();
            save();
            return instance;
        }

        try (Reader reader = Files.newBufferedReader(safeFile, StandardCharsets.UTF_8)) {
            T parsed = gson.fromJson(reader, configClass);
            if (parsed == null) {
                HeyNightLib.LOGGER.warn("Config file {} was empty, restoring defaults.", safeFile);
                instance = defaultFactory.get();
                save();
            } else {
                instance = parsed;
            }
        } catch (IOException | JsonParseException e) {
            HeyNightLib.LOGGER.error("Failed to read config file {}, using defaults.", safeFile, e);
            instance = defaultFactory.get();
        }
        return instance;
    }

    public void save() {
        if (instance == null) {
            instance = defaultFactory.get();
        }
        Path safeFile = PathSecurity.assertWithinDirectory(baseDir, filePath);
        try {
            Path parent = safeFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = PathSecurity.resolveSafeSiblingTemp(baseDir, safeFile);
            try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                gson.toJson(instance, configClass, writer);
            }
            try {
                Files.move(tmp, safeFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, safeFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            HeyNightLib.LOGGER.error("Failed to save config file {}.", safeFile, e);
        }
    }

    public Path getPath() {
        return filePath;
    }
}
