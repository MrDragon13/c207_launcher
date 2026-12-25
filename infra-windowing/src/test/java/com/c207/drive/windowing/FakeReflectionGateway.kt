package com.c207.drive.windowing

class FakeReflectionGateway(private val service: Any?) : ReflectionGateway {
    override fun taskManagerService(): Any? = service
}
