package dev.kilan.run;

import java.io.BufferedOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/** The files that all tasks of a program have opened, and the other operations on files. A handle stands for an open file. */
final class OpenFiles {

    private static final long INPUT = 0;
    private static final long OUTPUT = 1;
    /** Larger pieces are not faster, see docs/File-Models.md. */
    private static final int PIECE = 1 << 16;

    /** What becomes an {@code IoError}. */
    static final class Failure extends RuntimeException {

        final String kind;
        final String path;

        private Failure(String kind, String path, String message) {
            super(message, null, false, false);
            this.kind = kind;
            this.path = path;
        }
    }

    private interface Action<T> {
        T run() throws IOException;
    }

    /**
     * @param input null for a file that is written
     * @param stored what has to reach the disk, or null
     */
    private record Open(String path, InputStream input, FileDescriptor stored, OutputStream output) {}

    private final Map<Long, Open> open = new ConcurrentHashMap<>();
    private final AtomicLong next = new AtomicLong(2);

    private static <T> T attempt(String path, Action<T> action) {
        try {
            return action.run();
        } catch (NoSuchFileException e) {
            throw new Failure("NotFound", path, "there is no such file or directory");
        } catch (AccessDeniedException e) {
            throw new Failure("NotPermitted", path, "permission denied");
        } catch (DirectoryNotEmptyException e) {
            throw new Failure("Other", path, "the directory is not empty");
        } catch (NotDirectoryException e) {
            throw new Failure("Other", path, "this is no directory");
        } catch (FileAlreadyExistsException e) {
            throw new Failure("Other", path, "a file is in the way");
        } catch (IOException e) {
            String message = String.valueOf(e instanceof FileSystemException f && f.getReason() != null ? f.getReason() : e.getMessage());
            // Java has no exception of its own for it
            throw new Failure(message.contains("No space left") || message.contains("quota exceeded") ? "StorageFull" : "Other", path, message);
        } catch (InvalidPathException e) {
            throw new Failure("Other", path, "this name is not possible here: " + e.getReason());
        }
    }

    private long add(Open file) {
        long handle = next.getAndIncrement();
        open.put(handle, file);
        return handle;
    }

    long openReading(String path) {
        return attempt(path, () -> {
            requireFile(path);
            return add(new Open(path, Files.newInputStream(Path.of(path)), null, null));
        });
    }

    /** @param name the path that an error states */
    long openWriting(String path, String name) {
        return attempt(name, () -> {
            requireParent(path);
            requireNoDirectory(path);
            if (!Files.exists(Path.of(path))) {
                Files.createFile(Path.of(path));
            } else if (!Files.isWritable(Path.of(path))) {
                throw new AccessDeniedException(path);
            }
            // A channel would close itself when its thread is interrupted, even inside of a 'cleanup'
            FileOutputStream file = new FileOutputStream(path, true);
            // A device such as /dev/full has nothing to wait for
            boolean isStored = Files.isRegularFile(Path.of(path));
            return add(new Open(name, null, isStored ? file.getFD() : null, new BufferedOutputStream(file, PIECE)));
        });
    }

    byte[] read(long handle) {
        if (handle == INPUT) {
            return attempt("/dev/stdin", () -> piece(System.in));
        }
        Open file = require(handle);
        return attempt(file.path, () -> piece(file.input));
    }

    /** Returns as soon as something is there, so that a program can answer each line of a user. */
    private static byte[] piece(InputStream input) throws IOException {
        byte[] bytes = new byte[PIECE];
        int count = input.read(bytes);
        return count == PIECE ? bytes : Arrays.copyOf(bytes, Math.max(count, 0));
    }

    void write(long handle, byte[] bytes, PrintStream console) {
        if (handle == OUTPUT) {
            console.write(bytes, 0, bytes.length);
            if (console.checkError()) {
                throw new Failure("Other", "/dev/stdout", "the output cannot be written");
            }
            return;
        }
        Open file = require(handle);
        attempt(file.path, () -> {
            file.output.write(bytes);
            return null;
        });
    }

    void finish(long handle) {
        Open file = require(handle);
        attempt(file.path, () -> {
            file.output.flush();
            if (file.stored != null) {
                file.stored.sync();
            }
            file.output.close();
            return null;
        });
        open.remove(handle);
    }

    void close(long handle) {
        Open file = open.remove(handle);
        if (file == null) {
            return;
        }
        try {
            (file.input != null ? file.input : file.output).close();
        } catch (IOException e) {
            // Only after another error, which the program receives
        }
    }

    private Open require(long handle) {
        Open file = open.get(handle);
        if (file == null) {
            throw new Defect("the file is closed");
        }
        return file;
    }

    private static void requireNoDirectory(String path) {
        if (Files.isDirectory(Path.of(path))) {
            throw new Failure("Other", path, "this is a directory");
        }
    }

    /** So that a missing directory and a file in its place are different errors. */
    private static void requireParent(String path) throws IOException {
        Path parent = Path.of(path).toAbsolutePath().getParent();
        if (parent != null) {
            Files.readAttributes(parent, BasicFileAttributes.class);
            if (!Files.isDirectory(parent)) {
                throw new NotDirectoryException(path);
            }
        }
    }

    private static void requireFile(String path) throws IOException {
        Files.readAttributes(Path.of(path), BasicFileAttributes.class);
        requireNoDirectory(path);
    }

    static String target(String path) {
        return attempt(path, () -> {
            requireParent(path);
            requireNoDirectory(path);
            Path target = Files.isSymbolicLink(Path.of(path)) ? Path.of(path).toRealPath() : Path.of(path);
            // Taking the place of a device such as /dev/null would break the computer
            if (Files.exists(target) && !Files.isRegularFile(target)) {
                throw new Failure("Other", path, "this is no ordinary file");
            }
            return target.toString();
        });
    }

    static String createBeside(String path) {
        return attempt(path, () -> {
            Path target = Path.of(path);
            Path created = Files.createFile(target.resolveSibling("." + target.getFileName() + "." + UUID.randomUUID() + ".new"));
            if (Files.exists(target) && Files.getFileStore(target).supportsFileAttributeView("posix")) {
                Files.setPosixFilePermissions(created, Files.getPosixFilePermissions(target));
            }
            return created.toString();
        });
    }

    static void rename(String old, String created) {
        attempt(created, () -> Files.move(Path.of(old), Path.of(created), StandardCopyOption.ATOMIC_MOVE));
    }

    /** In the order of the names, because that of the disk would differ between computers. */
    static List<String> names(String path) {
        return attempt(path, () -> {
            try (Stream<Path> entries = Files.list(Path.of(path))) {
                return entries.map(entry -> {
                    String name = entry.getFileName().toString();
                    if (!Path.of(name).equals(entry.getFileName())) {
                        throw new Failure("Other", path, "the name of a file is not a text: " + name);
                    }
                    return name;
                }).sorted().toList();
            }
        });
    }

    /** Null if there is nothing. */
    static BasicFileAttributes attributes(String path) {
        return attempt(path, () -> {
            try {
                return Files.exists(Path.of(path)) ? Files.readAttributes(Path.of(path), BasicFileAttributes.class) : null;
            } catch (NoSuchFileException e) {
                return null;
            }
        });
    }

    static void createDirectories(String path) {
        attempt(path, () -> Files.createDirectories(Path.of(path)));
    }

    static void remove(String path) {
        attempt(path, () -> {
            Files.delete(Path.of(path));
            return null;
        });
    }
}
