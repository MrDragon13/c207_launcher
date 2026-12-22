package com.c207.drive.windowing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskGeometryResolverTest {
    @Test
    fun selectsMatchingPackageTaskIdAndHandlesMissing() {
        val entries = listOf(
            TaskSummary(taskId = 5, basePackage = "com.android.launcher3", topPackage = "com.android.launcher3"),
            TaskSummary(taskId = 61, basePackage = "ru.yandex.yandexnavi", topPackage = "ru.yandex.yandexnavi")
        )
        assertEquals(61, TaskGeometryResolver.findLatestTaskId(entries, "ru.yandex.yandexnavi"))
        assertNull(TaskGeometryResolver.findLatestTaskId(entries, "ru.dublgis.dgismobile"))
    }
}
