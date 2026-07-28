package org.as.edbo.report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

final class ReportDirectoryGuard {
    private ReportDirectoryGuard() {
    }


    static Path requireSafeForRecreation(Path requestedDirectory)
            throws IOException {
        Objects.requireNonNull(requestedDirectory, "requestedDirectory");

        Path candidate = canonicalize(requestedDirectory);
        rejectFilesystemRoot(candidate);

        Path home = systemDirectory("user.home");
        if (home != null) {
            rejectProtectedDirectoryOrAncestor(
                    candidate,
                    home,
                    "the user home directory"
            );
        }

        Path project = configuredProjectDirectory();
        if (project != null) {
            rejectProtectedDirectoryOrAncestor(
                    candidate,
                    project,
                    "the current project directory"
            );
        }

        return candidate;
    }

    private static void rejectFilesystemRoot(Path candidate) {
        Path root = candidate.getRoot();
        if (root != null && candidate.equals(root)) {
            throw unsafe(candidate, "a filesystem root");
        }
    }

    private static void rejectProtectedDirectoryOrAncestor(
            Path candidate,
            Path protectedDirectory,
            String description
    ) {
        if (candidate.equals(protectedDirectory)) {
            throw unsafe(candidate, description);
        }

        if (protectedDirectory.startsWith(candidate)) {
            throw unsafe(
                    candidate,
                    "an ancestor of " + description
            );
        }
    }

    private static Path configuredProjectDirectory() throws IOException {
        String configured = System.getProperty(
                "edbo.projectDirectory",
                System.getProperty("user.dir", "")
        );
        if (configured == null || configured.isBlank()) {
            return null;
        }
        return canonicalize(Path.of(configured));
    }

    private static Path systemDirectory(String property) throws IOException {
        String value = System.getProperty(property, "");
        if (value.isBlank()) {
            return null;
        }
        return canonicalize(Path.of(value));
    }


    private static Path canonicalize(Path path) throws IOException {
        Path absolute = path.toAbsolutePath().normalize();

        if (Files.exists(absolute, LinkOption.NOFOLLOW_LINKS)) {
            return absolute.toRealPath();
        }

        Deque<Path> missingParts = new ArrayDeque<>();
        Path existing = absolute;

        while (existing != null
                && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
            Path fileName = existing.getFileName();
            if (fileName != null) {
                missingParts.addFirst(fileName);
            }
            existing = existing.getParent();
        }

        if (existing == null) {
            return absolute;
        }

        Path canonical = existing.toRealPath();
        for (Path part : missingParts) {
            canonical = canonical.resolve(part);
        }
        return canonical.normalize();
    }

    private static IllegalArgumentException unsafe(
            Path path,
            String reason
    ) {
        return new IllegalArgumentException(
                "Refusing to recreate report directory '"
                        + path
                        + "' because it is "
                        + reason
                        + ". Choose a dedicated child directory, for example "
                        + "edbo-data/report."
        );
    }
}
