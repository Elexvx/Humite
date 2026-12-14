package com.elexvx.humite.ingestion;

import com.elexvx.humite.catalog.BookFormat;
import com.elexvx.humite.filemanagement.InternalPaths;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Watches readable NAS library root folders via NIO WatchService and automatically ingests
 * newly copied books after a brief settle window without requiring manual confirmation.
 */
@Component
@Profile({"api", "worker"})
public class LibraryRootWatchService {
    private static final Logger log = LoggerFactory.getLogger(LibraryRootWatchService.class);
    private static final long DEBOUNCE_MILLIS = 2_000L;

    private final LibraryRootRepository roots;
    private final LibraryScanCoordinator scanner;
    private final boolean watchEnabled;
    private final Map<WatchKey, WatchRegistration> registrations = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private WatchService watchService;
    private ScheduledThreadPoolExecutor debounceExecutor;
    private Thread watchThread;
    private ScheduledFuture<?> pendingScan;

    private record WatchRegistration(Path rootPath, Path directory) {}

    public LibraryRootWatchService(LibraryRootRepository roots, LibraryScanCoordinator scanner) {
        this(roots, scanner, true);
    }

    @Autowired
    public LibraryRootWatchService(
            LibraryRootRepository roots,
            LibraryScanCoordinator scanner,
            @Value("${humite.scan.watch-enabled:true}") boolean watchEnabled) {
        this.roots = roots;
        this.scanner = scanner;
        this.watchEnabled = watchEnabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!watchEnabled || !running.compareAndSet(false, true)) {
            return;
        }
        try {
            watchService = FileSystems.getDefault().newWatchService();
            debounceExecutor = new ScheduledThreadPoolExecutor(1, r -> {
                Thread t = new Thread(r, "humite-nas-watch-debounce");
                t.setDaemon(true);
                return t;
            });
            debounceExecutor.setRemoveOnCancelPolicy(true);
            refreshWatches();
            watchThread = new Thread(this::pollEvents, "humite-nas-watch");
            watchThread.setDaemon(true);
            watchThread.start();
        } catch (IOException exception) {
            running.set(false);
            log.warn("NAS directory WatchService unavailable; scheduled scans will still run: {}", exception.getMessage());
        }
    }

    @PreDestroy
    public void stop() {
        running.set(false);
        if (pendingScan != null) pendingScan.cancel(false);
        if (debounceExecutor != null) debounceExecutor.shutdownNow();
        if (watchService != null) {
            try {
                watchService.close();
            } catch (IOException exception) {
                log.debug("Failed to close library watch service cleanly: {}", exception.getMessage());
            }
        }
    }

    public synchronized void refreshWatches() {
        if (watchService == null || !running.get()) return;
        for (LibraryRoot root : roots.findAll()) {
            if (!root.canRead() || root.status() == LibraryRoot.RootStatus.OFFLINE) continue;
            try {
                Path rootPath = Path.of(root.canonicalPath() == null ? root.configuredPath() : root.canonicalPath()).toRealPath();
                if (!Files.isDirectory(rootPath)) continue;
                registerTree(rootPath, rootPath);
            } catch (IOException exception) {
                log.debug("Unable to watch library root {}: {}", root.name(), exception.getMessage());
            }
        }
    }

    private void registerTree(Path rootPath, Path start) throws IOException {
        Files.walkFileTree(start, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (!dir.equals(rootPath) && isInternal(rootPath, dir)) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                registerDirectory(rootPath, dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void registerDirectory(Path rootPath, Path directory) throws IOException {
        boolean alreadyRegistered = registrations.values().stream()
                .anyMatch(reg -> reg.directory().equals(directory));
        if (alreadyRegistered) return;
        WatchKey key = directory.register(watchService,
                StandardWatchEventKinds.ENTRY_CREATE,
                StandardWatchEventKinds.ENTRY_MODIFY);
        registrations.put(key, new WatchRegistration(rootPath, directory));
    }

    private void pollEvents() {
        while (running.get()) {
            WatchKey key = takeNextKey();
            if (key == null) break;
            processWatchKey(key);
        }
    }

    private WatchKey takeNextKey() {
        try {
            return watchService.take();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ClosedWatchServiceException closed) {
            return null;
        } catch (Exception exception) {
            log.warn("Unexpected error polling library watch events: {}", exception.getMessage());
            return null;
        }
    }

    private void processWatchKey(WatchKey key) {
        WatchRegistration registration = registrations.get(key);
        if (registration == null) {
            key.reset();
            return;
        }
        boolean relevant = false;
        for (WatchEvent<?> event : key.pollEvents()) {
            if (handleWatchEvent(event, registration)) {
                relevant = true;
            }
        }
        if (!key.reset()) {
            registrations.remove(key);
        }
        if (relevant) {
            scheduleScan();
        }
    }

    private boolean handleWatchEvent(WatchEvent<?> event, WatchRegistration registration) {
        if (event.kind() == StandardWatchEventKinds.OVERFLOW) return true;
        Object ctx = event.context();
        if (!(ctx instanceof Path relativeName)) return false;
        Path resolved = registration.directory().resolve(relativeName);
        if (isInternal(registration.rootPath(), resolved)) return false;
        if (Files.isDirectory(resolved)) {
            try {
                registerTree(registration.rootPath(), resolved);
                return true;
            } catch (IOException exception) {
                log.debug("Unable to watch newly created directory {}: {}", resolved, exception.getMessage());
                return false;
            }
        }
        return BookFormat.fromFilename(relativeName.toString()).isPresent();
    }

    private synchronized void scheduleScan() {
        if (!running.get() || debounceExecutor == null) return;
        if (pendingScan != null) {
            pendingScan.cancel(false);
        }
        pendingScan = debounceExecutor.schedule(() -> {
            try {
                var summary = scanner.scanAll();
                if (summary.changed() > 0) {
                    log.info("Auto-ingested {} book changes from watched NAS folders", summary.changed());
                }
            } catch (Exception exception) {
                log.warn("Watched NAS scan failed: {}", exception.getMessage());
            }
        }, DEBOUNCE_MILLIS, TimeUnit.MILLISECONDS);
    }

    private boolean isInternal(Path rootPath, Path target) {
        if (!target.startsWith(rootPath) || target.equals(rootPath)) return false;
        Path rel = rootPath.relativize(target);
        return rel.getNameCount() > 0 && InternalPaths.DIRECTORIES.contains(rel.getName(0).toString());
    }
}
