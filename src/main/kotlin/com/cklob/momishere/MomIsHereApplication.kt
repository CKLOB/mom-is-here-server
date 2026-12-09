package com.cklob.momishere

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication
import org.springframework.scheduling.annotation.EnableScheduling

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
class MomIsHereApplication

fun main(args: Array<String>) {
    runApplication<MomIsHereApplication>(*args)
}
