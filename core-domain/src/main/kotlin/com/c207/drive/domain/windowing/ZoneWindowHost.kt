package com.c207.drive.domain.windowing

interface ZoneWindowHost : com.c207.drive.domain.LifecycleBound {
    fun showZone(zoneId: String)
    fun hideZone(zoneId: String)
}