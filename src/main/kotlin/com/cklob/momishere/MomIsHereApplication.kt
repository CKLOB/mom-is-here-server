package com.cklob.momishere

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class MomIsHereApplication

fun main(args: Array<String>) {
    runApplication<MomIsHereApplication>(*args)
}
