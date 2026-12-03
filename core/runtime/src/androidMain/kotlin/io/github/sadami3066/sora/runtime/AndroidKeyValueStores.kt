package io.github.sadami3066.sora.runtime

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore

private val Context.modelDataStore by preferencesDataStore(name = "model_config")
private val Context.workspaceStore by preferencesDataStore(name = "workspaces")

fun ModelConfigStore(context: Context): ModelConfigStore =
    ModelConfigStore(DataStoreKeyValueStore(context.applicationContext.modelDataStore))

fun WorkspaceStore(context: Context): WorkspaceStore =
    WorkspaceStore(DataStoreKeyValueStore(context.applicationContext.workspaceStore))
