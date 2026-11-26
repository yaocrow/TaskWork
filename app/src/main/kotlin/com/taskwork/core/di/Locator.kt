package com.taskwork.core.di

import android.content.Context
import com.taskwork.TaskWorkApplication

fun Context.appContainer(): AppContainer =
    (applicationContext as TaskWorkApplication).container
