package com.example.ui.hud;

import com.example.service.HomeIllustrationLibrary;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** 測試用：把資料夾裡的圖片整理成「已下載的首頁插圖」（#1368）。 */
final class HomeIllustrationTestLibs {

    private HomeIllustrationTestLibs() {
    }

    /** 資料夾裡的 png／jpg 依檔名排序，改名成 {@code <id>.jpg} 並寫 index.json。 */
    static HomeIllustrationLibrary from(Path dir) {
        try {
            List<Path> images = new ArrayList<>();
            try (Stream<Path> list = Files.list(dir)) {
                list.filter(p -> {
                    String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                    return n.endsWith(".png") || n.endsWith(".jpg");
                }).sorted().forEach(images::add);
            }
            StringBuilder json = new StringBuilder("[");
            for (Path img : images) {
                String name = img.getFileName().toString();
                String id = name.substring(0, name.lastIndexOf('.')).toLowerCase(Locale.ROOT);
                Path target = dir.resolve(id + ".jpg");
                if (!target.equals(img)) {
                    Files.move(img, target);
                }
                if (json.length() > 1) {
                    json.append(',');
                }
                json.append("{\"id\":\"").append(id).append("\",\"title\":\"").append(id)
                        .append("\",\"sha256\":\"x\"}");
            }
            json.append(']');
            Files.writeString(dir.resolve("index.json"), json.toString(), StandardCharsets.UTF_8);
            return new HomeIllustrationLibrary(dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static HomeIllustrationLibrary empty() {
        try {
            return new HomeIllustrationLibrary(Files.createTempDirectory("pc1368-empty"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
