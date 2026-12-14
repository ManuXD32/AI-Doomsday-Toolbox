package com.example.llamadroid.service

/**
 * Shared child-process environment for the ncnn tools (rife, realsr, realcugan).
 *
 * The statically linked OpenMP runtime aborts with "OMP: Error #13 kmp_affinity.cpp" (exit 134)
 * in the app process cpuset, so thread affinity handling is turned off for every launch.
 */
object NcnnProcessEnvironment {
    const val KMP_AFFINITY_KEY = "KMP_AFFINITY"
    const val KMP_AFFINITY_VALUE = "disabled"

    fun apply(environment: MutableMap<String, String>) {
        environment[KMP_AFFINITY_KEY] = KMP_AFFINITY_VALUE
    }

    fun apply(builder: ProcessBuilder): ProcessBuilder {
        apply(builder.environment())
        return builder
    }
}
