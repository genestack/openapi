/*
 * Copyright (c) 2011-2025 Genestack Limited
 * All Rights Reserved
 * THIS IS UNPUBLISHED PROPRIETARY SOURCE CODE OF GENESTACK LIMITED
 * The copyright notice above does not evidence any
 * actual or intended publication of such source code.
 */

import org.openapitools.generator.gradle.plugin.tasks.GenerateTask
import com.genestack.openapi.MergeSpecifications
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.Path as KotlinPath

plugins {
    alias(libs.plugins.openapi.generator)
}

val sourceDirectory = "$rootDir/openapi/v1"

val openApiVersion: String = System.getenv("OPENAPI_VERSION")
val mergedFileName = "odmApi.yaml"
val mergedFilePath = "${sourceDirectory}/${mergedFileName}"

// The old (e.g. ExpressionUser + ExpressionCurator) and new (e.g. Expression) operations share these response schemas,
// and the generator names a shared schema after the first operation in alphabetical order. Keep the names that
// the client had before the common endpoints, because client code imports them.
// Remove this block after deprecated endpoints deletion
val keptInlineSchemaNames = mapOf(
    "getExpression" to listOf("", "_feature", "_itemOrigin"),
    "getFlowCytometry" to listOf("", "_feature", "_value"),
    "getVariant" to listOf("", "_variant")
).flatMap { (operationId, suffixes) ->
    suffixes.map { "${operationId}_200_response$it" to "${operationId}AsCurator_200_response$it" }
}.toMap()

tasks {
    val mergeSpecifications by registering(MergeSpecifications::class) {
        inputFiles.set(provider { // provider to calculate during runtime, not configuration loading time
            KotlinPath(sourceDirectory)
                .listDirectoryEntries("*.yaml")
                .sorted()
                .map { layout.projectDirectory.file("${sourceDirectory}/${it.name}") }
        })
        outputFile.set(layout.projectDirectory.file(mergedFilePath))
    }
    val generateOdmApiPython by registering(GenerateTask::class) {
        dependsOn(mergeSpecifications)
        generatorName.set("python")
        inputSpec.set(mergedFilePath)
        outputDir.set("$rootDir/generated/python")
        packageName.set("odm_api")
        gitUserId.set("genestack")
        gitRepoId.set("openapi")
        nameMappings.set(mapOf("genestack:accession" to "genestackaccession"))
        inlineSchemaNameMappings.set(keptInlineSchemaNames)
        configOptions = mapOf(
            "packageVersion" to openApiVersion,
            // Workaround for https://github.com/OpenAPITools/openapi-generator/issues/21619
            // The second version asks for license, which we can't provide due to unavailability of
            // "licenseName" and "licenseUrl" fields in the specification for python generator.
            "poetry1" to "true",
            // All float fields accept "NaN", "Infinity", "-Infinity" values
            "mapNumberTo" to "float"
//            "disallowAdditionalPropertiesIfNotPresent" to "true"
        )
    }
    val generateOdmApiR by registering(GenerateTask::class) {
        dependsOn(mergeSpecifications)
        generatorName.set("r")
        inputSpec.set(mergedFilePath)
        outputDir.set("$rootDir/generated/r")
        packageName.set("odmApi")
        gitUserId.set("genestack")
        gitRepoId.set("openapi")
        nameMappings.set(mapOf("genestack:accession" to "genestackaccession"))
        inlineSchemaNameMappings.set(keptInlineSchemaNames)
        configOptions = mapOf(
            "packageVersion" to openApiVersion
//            "disallowAdditionalPropertiesIfNotPresent" to "true"
        )
        // The generator does not send the body of a DELETE request in the R client. DELETE /api/v1/studies/{id}/access
        // needs it. If a new version of the generator changes this code, the build fails: then examine whether the
        // client sends the body, and update or remove this block.
        val apiClient = file("$rootDir/generated/r/R/api_client.R")
        doLast {
            val source = apiClient.readText()
            val withoutBody = "httr::DELETE(url, query = query_params, headers, http_timeout,"
            check(source.split(withoutBody).size == 3) { "Cannot add the body to the DELETE requests of $apiClient" }
            apiClient.writeText(
                source.replace(withoutBody, "httr::DELETE(url, query = query_params, headers, body = body, http_timeout,")
            )
        }
    }
    val generateAll by registering(GradleBuild::class) {
        file("$rootDir/generated").deleteRecursively()
        tasks = listOf(
            generateOdmApiPython.name,
            generateOdmApiR.name
        )
    }
}
