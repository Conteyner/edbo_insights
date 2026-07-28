package org.as.edbo.report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ReportDirectoryGuardTest {
    private ReportDirectoryGuardTest() {
    }

    public static void main(String[] args) throws Exception {
        Path fakeProject = Files.createTempDirectory("edbo-project-")
                .toRealPath();
        String previousProject = System.getProperty("edbo.projectDirectory");
        System.setProperty("edbo.projectDirectory", fakeProject.toString());

        try {
            rejectsFilesystemRoot();
            rejectsHomeDirectory();
            rejectsProjectDirectory(fakeProject);
            rejectsProjectAncestor(fakeProject);
            allowsDedicatedChildDirectory(fakeProject);
            resolvesSymlinkedHomeWhenSupported();
            System.out.println("ReportDirectoryGuardTest: OK");
        } finally {
            if (previousProject == null) {
                System.clearProperty("edbo.projectDirectory");
            } else {
                System.setProperty("edbo.projectDirectory", previousProject);
            }
            Files.deleteIfExists(fakeProject);
        }
    }

    private static void rejectsFilesystemRoot() throws Exception {
        Path root = Path.of(System.getProperty("user.dir"))
                .toAbsolutePath()
                .getRoot();
        if (root != null) {
            expectRejected(root, "filesystem root");
        }
    }

    private static void rejectsHomeDirectory() throws Exception {
        String home = System.getProperty("user.home", "");
        if (!home.isBlank()) {
            expectRejected(Path.of(home), "home directory");
        }
    }

    private static void rejectsProjectDirectory(Path project)
            throws Exception {
        expectRejected(project, "project directory");
    }

    private static void rejectsProjectAncestor(Path project)
            throws Exception {
        Path parent = project.getParent();
        if (parent != null && !parent.equals(project.getRoot())) {
            expectRejected(parent, "ancestor");
        }
    }

    private static void allowsDedicatedChildDirectory(Path project)
            throws Exception {
        Path report = project.resolve("edbo-data").resolve("report");
        Path accepted = ReportDirectoryGuard.requireSafeForRecreation(report);
        check(
                accepted.equals(report.toAbsolutePath().normalize()),
                "dedicated report child must be accepted"
        );
    }

    private static void resolvesSymlinkedHomeWhenSupported()
            throws Exception {
        String homeValue = System.getProperty("user.home", "");
        if (homeValue.isBlank()) {
            return;
        }

        Path temporary = Files.createTempDirectory("edbo-path-guard-");
        Path link = temporary.resolve("home-link");
        try {
            Files.createSymbolicLink(link, Path.of(homeValue));
            expectRejected(link, "home directory");
        } catch (UnsupportedOperationException | IOException exception) {
            // Windows may require elevated privileges for symbolic links.
        } finally {
            Files.deleteIfExists(link);
            Files.deleteIfExists(temporary);
        }
    }

    private static void expectRejected(Path path, String expectedText)
            throws Exception {
        try {
            ReportDirectoryGuard.requireSafeForRecreation(path);
            throw new AssertionError("Expected unsafe path rejection: " + path);
        } catch (IllegalArgumentException exception) {
            check(
                    exception.getMessage().contains(expectedText),
                    "Unexpected rejection message: " + exception.getMessage()
            );
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
