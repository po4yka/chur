import Darwin
import Foundation
import XCTest
@testable import ChurScratch

final class PrivateStorageTests: XCTestCase {
    func testUpgradeProtectsExistingAndFutureFilesInsideTheVaultOnly() throws {
        let manager = FileManager.default
        let documents = manager.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? manager.removeItem(at: documents) }
        let vault = documents.appendingPathComponent("chur")
        let catalog = vault.appendingPathComponent("vaults/identity")
        let registry = vault.appendingPathComponent("registry")
        try manager.createDirectory(at: catalog, withIntermediateDirectories: true)
        try manager.createDirectory(at: registry, withIntermediateDirectories: true)
        let privateFiles = ["catalog.db", "catalog.db-wal", "catalog.db-shm", "catalog.db-journal"].map {
            catalog.appendingPathComponent($0)
        } + [registry.appendingPathComponent("descriptor.tmp")]
        let publicNote = documents.appendingPathComponent("notes.json")
        for file in privateFiles + [publicNote] {
            try Data([42]).write(to: file)
            let handle = try FileHandle(forWritingTo: file)
            XCTAssertEqual(fcntl(handle.fileDescriptor, F_SETPROTECTIONCLASS, 3), 0)
            XCTAssertEqual(fcntl(handle.fileDescriptor, F_GETPROTECTIONCLASS), 3,
                "The migration fixture must start in Class C.")
            try handle.close()
        }

        try PrivateStorage.prepare(at: vault)
        try PrivateStorage.prepare(at: vault)
        let nested = catalog.appendingPathComponent("scratch")
        try manager.createDirectory(at: nested, withIntermediateDirectories: false)
        let newFile = nested.appendingPathComponent("temporary")
        try Data([42]).write(to: newFile)
        for file in privateFiles + [newFile] {
            XCTAssertEqual(try protection(of: file), 1)
            XCTAssertEqual(try Data(contentsOf: file), Data([42]))
        }
        XCTAssertEqual(try protection(of: publicNote), 3)
        XCTAssertEqual(try vault.resourceValues(forKeys: [.isExcludedFromBackupKey]).isExcludedFromBackup, true)
    }

    func testMigrationRefusesLinksAndRetriesAfterAnIncompletePass() throws {
        let manager = FileManager.default
        let documents = manager.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? manager.removeItem(at: documents) }
        let vault = documents.appendingPathComponent("chur")
        let publicDir = documents.appendingPathComponent("public")
        try manager.createDirectory(at: publicDir, withIntermediateDirectories: true)
        try manager.createSymbolicLink(at: vault, withDestinationURL: publicDir)
        XCTAssertThrowsError(try PrivateStorage.prepare(at: vault))
        try manager.removeItem(at: vault)
        let nested = vault.appendingPathComponent("vaults/identity")
        try manager.createDirectory(at: nested, withIntermediateDirectories: true)
        let link = nested.appendingPathComponent("linked")
        try manager.createSymbolicLink(at: link, withDestinationURL: publicDir)
        XCTAssertThrowsError(try PrivateStorage.prepare(at: vault))
        try manager.removeItem(at: link)
        let journal = nested.appendingPathComponent("catalog.db-journal")
        try Data([1]).write(to: journal)
        let handle = try FileHandle(forWritingTo: journal)
        XCTAssertEqual(fcntl(handle.fileDescriptor, F_SETPROTECTIONCLASS, 3), 0)
        try handle.close()
        try PrivateStorage.prepare(at: vault)
        XCTAssertEqual(try protection(of: journal), 1)
    }

    private func protection(of url: URL) throws -> Int32 {
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        return fcntl(handle.fileDescriptor, F_GETPROTECTIONCLASS)
    }
}
