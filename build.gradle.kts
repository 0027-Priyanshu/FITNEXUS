import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import javax.inject.Inject

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
}

abstract class StartFitnexusLocalBackendTask : DefaultTask() {

    @get:Inject
    abstract val execOperations: ExecOperations

    @get:Internal
    abstract val repoRootDir: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val startupScript: RegularFileProperty

    init {
        group = "fitnexus"
        description = "Ensures local PostgreSQL and the FITNEXUS Spring Boot backend are running and healthy before launching :app."
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun startBackend() {
        val scriptFile = startupScript.get().asFile
        if (!scriptFile.exists()) {
            throw GradleException("FITNEXUS startup script not found: ${scriptFile.absolutePath}")
        }
        execOperations.exec {
            workingDir = repoRootDir.get().asFile
            commandLine("/bin/bash", scriptFile.absolutePath)
            isIgnoreExitValue = false
        }
    }
}

tasks.register<StartFitnexusLocalBackendTask>("startFitnexusLocalBackend") {
    repoRootDir.set(layout.projectDirectory)
    startupScript.set(layout.projectDirectory.file("scripts/dev/start-fitnexus-local.sh"))
}
