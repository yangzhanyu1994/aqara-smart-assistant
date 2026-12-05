package com.aqaraassistant.app

import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner

/** Single app-scoped [V3LocalHomeModel] shared by Main and Assist activities. */
fun ComponentActivity.appHomeModel(): V3LocalHomeModel =
    ViewModelProvider(
        application as ViewModelStoreOwner,
        ViewModelProvider.AndroidViewModelFactory.getInstance(application),
    )[V3LocalHomeModel::class.java]