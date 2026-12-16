package com.clipvault.app.data.local

enum class ClipItemType {
    TEXT,
    IMAGE
}

enum class ClipCategory {
    LINK,
    CODE,
    PHONE,
    EMAIL,
    NOTE,
    IMAGE
}

enum class SyncStatus {
    PENDING,
    SYNCING,
    SYNCED,
    FAILED,
    PERMANENT_ERROR
}
