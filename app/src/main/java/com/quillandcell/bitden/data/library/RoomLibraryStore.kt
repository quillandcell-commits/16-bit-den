package com.quillandcell.bitden.data.library

import com.quillandcell.bitden.data.db.DenDatabase
import com.quillandcell.bitden.data.db.GameEntity

/** Room-backed [LibraryStore] for the scanner. Blocking calls; run on Dispatchers.IO. */
class RoomLibraryStore(private val db: DenDatabase) : LibraryStore {
    override fun gamesInFolder(folderId: Long): List<GameEntity> = db.games().inFolderBlocking(folderId)
    override fun crcOwningSaveName(saveName: String): Long? = db.games().crcOwningSaveNameBlocking(saveName)
    override fun singleFileGameWithCrc(crc32: Long): GameEntity? = db.games().singleFileWithCrcBlocking(crc32)
    override fun upsert(game: GameEntity): Long = db.games().upsertBlocking(game)
    override fun delete(ids: List<Long>) = db.games().deleteAllBlocking(ids)
    override fun markScanned(folderId: Long, time: Long) = db.romFolders().markScannedBlocking(folderId, time)
}
