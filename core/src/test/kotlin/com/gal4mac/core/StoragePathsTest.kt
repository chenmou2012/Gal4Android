package com.gal4mac.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoragePathsTest {
    @Test fun primaryTreeUriMapsToInternalStorage() {
        assertEquals(
            "/storage/emulated/0/Download/Games/Sanoba Witch",
            StoragePaths.toFilePath(
                "content://com.android.externalstorage.documents/tree/primary%3ADownload%2FGames%2FSanoba%20Witch",
            ),
        )
    }

    @Test fun storageRoot() {
        assertEquals(
            "/storage/emulated/0",
            StoragePaths.toFilePath("content://com.android.externalstorage.documents/tree/primary%3A"),
        )
    }

    @Test fun absolutePathIsKept() {
        assertEquals("/storage/emulated/0/Games/A", StoragePaths.toFilePath("/storage/emulated/0/Games/A"))
    }

    @Test fun unsupportedLocationsReturnNull() {
        assertNull(StoragePaths.toFilePath("content://com.android.externalstorage.documents/tree/1234-ABCD%3AGames"))
        assertNull(StoragePaths.toFilePath("content://com.android.providers.downloads.documents/tree/downloads"))
    }
}
