package com.hs1n.heynightlib.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.hs1n.heynightlib.HeyNightLib;
import dev.architectury.platform.Platform;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Supplier;

public class SimpleJsonConfig<T> {
    private static final Gson DEFAULT_GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private final Path filePath;
    private final Class<T> configClass;
    private final Supplier<T> defaultFactory;
    private final Gson gson;
    private T instance;

    public SimpleJsonConfig(String fileName, Class<T> configClass, Supplier<T> defaultFactory) {
        this(fileName, configClass, defaultFactory, DEFAULT_GSON);
    }

    public SimpleJsonConfig(String fileName, Class<T> configClass, Supplier<T> defaultFactory, Gson gson) {
        String normalized = fileName.endsWith(".json") ? fileName : fileName + ".json";
        this.filePath = Platform.getConfigFolder().resolve(normalized);
        this.configClass = Objects.requireNonNull(configClass, "configClass");
        this.defaultFactory = Objects.requireNonNull(defaultFactory, "defaultFactory");
        this.gson = Objects.requireNonNull(gson, "gson");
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
        if (!Files.exists(filePath)) {
            instance = defaultFactory.get();
            save();
            return instance;
        }

        try (Reader reader = Files.newBufferedReader(filePath, StandardCharsets.UTF_8)) {
            T parsed = gson.fromJson(reader, configClass);
            if (parsed == null) {
                HeyNightLib.LOGGER.warn("Config file {} was empty, restoring defaults.", filePath);
                instance = defaultFactory.get();
                save();
            } else {
                instance = parsed;
            }
        } catch (IOException | JsonParseException e) {
            HeyNightLib.LOGGER.error("Failed to read config file {}, using defaults.", filePath, e);
            instance = defaultFactory.get();
        }
        return instance;
    }

    public void save() {
        if (instance == null) {
            instance = defaultFactory.get();
        }
        try {
            Path parent = filePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try (Writer writer = Files.newBufferedWriter(filePath, StandardCharsets.UTF_8)) {
                gson.toJson(instance, configClass, writer);
            }
        } catch (IOException e) {
            HeyNightLib.LOGGER.error("Failed to save config file {}.", filePath, e);
        }
    }

    public Path getPath() {
        return filePath;
    }
}
