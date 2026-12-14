package com.example.llamadroid.util

import android.content.Context
import com.example.llamadroid.LlamaApplication
import com.example.llamadroid.data.db.RestoreCoordinator

/**
 * Services get their own base context from the framework, which uses the SYSTEM locale rather than
 * the in-app language. Services call this from `attachBaseContext` so `getString` (progress text,
 * notifications) follows the language selected in Settings.
 */
fun localizedServiceBase(newBase: Context): Context =
    if (RestoreCoordinator.isMaintenance(newBase)) newBase else LlamaApplication.updateLocale(newBase)

/** Base for app services: applies the in-app language to the service's own context (see [localizedServiceBase]). */
abstract class LocalizedService : android.app.Service() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(localizedServiceBase(newBase))
    }
}
