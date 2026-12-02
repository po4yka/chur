import Darwin
import Foundation

/// Prepare the app-private vault before Rust opens it. The Share Extension has a separate container.
enum PrivateStorage {
    // Apple File System Reference, "Protection Classes": PROTECTION_CLASS_A is FileProtectionType.complete.
    private static let complete: Int32 = 1
    private static let migrated = "dev.po4yka.chur.private-storage.class-a.v1"

    static func prepare(at root: URL) throws {
        if mkdir(root.path, S_IRWXU) != 0 && errno != EEXIST { throw failure() }
        let fd = open(root.path, O_RDONLY | O_DIRECTORY | O_NOFOLLOW | O_CLOEXEC)
        guard fd >= 0 else { throw failure() }
        defer { close(fd) }

        try (root as NSURL).setResourceValue(true, forKey: .isExcludedFromBackupKey)
        var version: UInt8 = 0
        let count = fgetxattr(fd, migrated, &version, 1, 0, 0)
        if count < 0 && errno != ENOATTR && errno != ERANGE { throw failure() }
        if count == 1, version == 1, fcntl(fd, F_GETPROTECTIONCLASS) == complete { return }

        try protectTree(fd)
        // A failure or interrupted upgrade leaves the tree eligible for a complete retry.
        version = 1
        guard fsetxattr(fd, migrated, &version, 1, 0, 0) == 0 else { throw failure() }
    }

    private static func protectTree(_ fd: Int32) throws {
        var info = stat()
        guard fstat(fd, &info) == 0 else { throw failure() }
        let kind = info.st_mode & S_IFMT
        guard kind == S_IFDIR || (kind == S_IFREG && info.st_nlink == 1) else {
            throw POSIXError(.EINVAL)
        }
        if fcntl(fd, F_GETPROTECTIONCLASS) != complete {
            guard fcntl(fd, F_SETPROTECTIONCLASS, complete) == 0 else { throw failure() }
            let observed = fcntl(fd, F_GETPROTECTIONCLASS)
            guard observed >= 0 else { throw failure() }
            // A successful read with a different class does not set errno.
            guard observed == complete else { throw POSIXError(.ENOTSUP) }
        }
        guard kind == S_IFDIR else { return }

        // fdopendir takes ownership. Keep the original open for relative, no-follow child opens.
        let copy = dup(fd)
        guard copy >= 0 else { throw failure() }
        guard let directory = fdopendir(copy) else {
            let error = failure()
            close(copy)
            throw error
        }
        defer { closedir(directory) }
        while true {
            errno = 0
            guard let entry = readdir(directory) else {
                if errno != 0 { throw failure() }
                return
            }
            try withUnsafePointer(to: &entry.pointee.d_name) { tuple in
                let name = UnsafeRawPointer(tuple).assumingMemoryBound(to: CChar.self)
                if strcmp(name, ".") == 0 || strcmp(name, "..") == 0 { return }
                let child = openat(fd, name, O_RDONLY | O_NOFOLLOW | O_NONBLOCK | O_CLOEXEC)
                guard child >= 0 else { throw failure() }
                defer { close(child) }
                try protectTree(child)
            }
        }
    }

    private static func failure() -> POSIXError {
        POSIXError(POSIXErrorCode(rawValue: errno) ?? .EIO)
    }
}
