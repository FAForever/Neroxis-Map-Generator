package com.faforever.neroxis.generator.texture;

import com.faforever.neroxis.util.dds.DDSReader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads textures from the archives of the game and of FAF
 */
public final class GameTextures implements AutoCloseable {
    private static final Pattern FAF_ARCHIVE = Pattern.compile("env\\.nx\\d+");
    private static final String GAME_ARCHIVE = "env.scd";
    private static final String ARCHIVE_FOLDER = "gamedata";
    private final List<ZipFile> archives = new ArrayList<>();
    private final Map<String, Source> sources = new HashMap<>();

    /**
     * @param folders folders of the game and of FAF, or the gamedata folders in them. What FAF brings along goes first,
     *                the order of the folders does not matter
     */
    public GameTextures(List<Path> folders) throws IOException {
        List<Path> files = new ArrayList<>();
        for (Path folder : folders) {
            files.addAll(findArchives(folder));
        }
        files.sort(Comparator.comparing((Path file) -> fileName(file).equals(GAME_ARCHIVE))
                             .thenComparing(GameTextures::fileName));
        try {
            for (Path file : files) {
                ZipFile archive = new ZipFile(file.toFile());
                archives.add(archive);
                Enumeration<? extends ZipEntry> entries = archive.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    sources.putIfAbsent(entry.getName().toLowerCase(Locale.ROOT), new Source(archive, entry));
                }
            }
        } catch (IOException e) {
            close();
            throw e;
        }
    }

    private static List<Path> findArchives(Path folder) throws IOException {
        List<Path> archives = new ArrayList<>();
        if (!Files.isDirectory(folder)) {
            return archives;
        }
        try (Stream<Path> children = Files.list(folder)) {
            for (Path child : children.toList()) {
                String name = fileName(child);
                if (name.equals(GAME_ARCHIVE) || FAF_ARCHIVE.matcher(name).matches()) {
                    archives.add(child);
                } else if (name.equals(ARCHIVE_FOLDER) && !fileName(folder).equals(ARCHIVE_FOLDER)) {
                    archives.addAll(findArchives(child));
                }
            }
        }
        return archives;
    }

    private static String fileName(Path path) {
        Path name = path.getFileName();
        return name == null ? "" : name.toString().toLowerCase(Locale.ROOT);
    }

    /**
     * @param texture path below env without the ending
     * @param endings the first one that exists is used
     */
    public Picture read(String texture, String... endings) throws IOException {
        for (String ending : endings) {
            Source source = sources.get(("env/" + texture + ending).toLowerCase(Locale.ROOT));
            if (source == null) {
                continue;
            }
            byte[] bytes;
            try (InputStream in = source.archive().getInputStream(source.entry())) {
                bytes = in.readAllBytes();
            }
            int size = DDSReader.getWidth(bytes);
            int[] pixels = DDSReader.read(bytes, DDSReader.ARGB, 0);
            if (pixels == null || size != DDSReader.getHeight(bytes)) {
                throw new IOException("Texture %s%s has an unknown format".formatted(texture, ending));
            }
            return new Picture(size, pixels);
        }
        throw new IOException("Texture %s%s is not in the archives of the game %s".formatted(texture, endings[0],
                                                                                             archives.stream()
                                                                                                     .map(ZipFile::getName)
                                                                                                     .toList()));
    }

    @Override
    public void close() throws IOException {
        for (ZipFile archive : archives) {
            archive.close();
        }
    }

    private record Source(ZipFile archive, ZipEntry entry) {}

    public record Picture(int size, int[] argb) {}
}
