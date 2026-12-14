package dev.intigam.upmon.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Collection;
import java.util.Comparator;
import java.util.stream.Stream;

/** Parçaları diskte tutan basit depo: {root}/parts/{uploadId}/{n}.part, birleşmiş dosyalar {root}/completed/. */
public final class PartStorage {

    private final Path root;

    public PartStorage(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    public long savePart(String uploadId, int partNumber, InputStream body) throws IOException {
        Path dir = partsDir(uploadId);
        Files.createDirectories(dir);
        Path target = dir.resolve(partNumber + ".part");
        Files.copy(body, target, StandardCopyOption.REPLACE_EXISTING);
        return Files.size(target);
    }

    /** Parçaları numara sırasıyla tek dosyada birleştirir ve parça klasörünü siler. */
    public Path assemble(String uploadId, String fileName, Collection<Integer> partNumbers) throws IOException {
        Path completed = root.resolve("completed");
        Files.createDirectories(completed);
        Path target = completed.resolve(safe(uploadId) + "__" + safe(fileName == null ? "dosya" : fileName));
        try (OutputStream out = Files.newOutputStream(target, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            for (int partNumber : partNumbers.stream().sorted().toList()) {
                Path part = partsDir(uploadId).resolve(partNumber + ".part");
                if (Files.exists(part)) {
                    Files.copy(part, out);
                }
            }
        }
        deleteParts(uploadId);
        return target;
    }

    public void deleteParts(String uploadId) {
        deleteRecursively(partsDir(uploadId));
    }

    public void clear() {
        deleteRecursively(root);
    }

    private Path partsDir(String uploadId) {
        return root.resolve("parts").resolve(safe(uploadId));
    }

    /** Yol ayırıcılarını ve beklenmeyen karakterleri temizler; kullanıcı girdisi dosya yoluna karışmasın. */
    private static String safe(String value) {
        String cleaned = value.replaceAll("[^\\p{L}\\p{N}._-]", "_");
        if (cleaned.isBlank() || cleaned.chars().allMatch(c -> c == '.')) {
            return "_";
        }
        return cleaned.length() > 120 ? cleaned.substring(cleaned.length() - 120) : cleaned;
    }

    private static void deleteRecursively(Path path) {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(path)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
