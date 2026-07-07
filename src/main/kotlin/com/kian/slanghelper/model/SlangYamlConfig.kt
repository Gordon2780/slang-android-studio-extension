package com.kian.slanghelper.model

data class SlangYamlConfig(
    val baseLocale: String? = null,
    val inputDirectory: String? = null,
    val inputFilePattern: String? = null,
    val outputFile: String? = null,
    val outputDirectory: String? = null,
    val outputFileName: String? = null,
)
