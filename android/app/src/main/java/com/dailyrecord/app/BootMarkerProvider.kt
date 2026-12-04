package com.dailyrecord.app

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri

/**
 * 极早期启动标记：ContentProvider.onCreate 先于 Application.onCreate 执行。
 * 若闪退发生在该阶段之后、Application 之前（如静态初始化、provider 链），里程碑日志仍能记录。
 */
class BootMarkerProvider : ContentProvider() {

    override fun onCreate(): Boolean {
        BootLog.mark("provider.onCreate")
        return true
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
