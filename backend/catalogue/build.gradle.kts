// Module catalogue. Step 1 ships only its first tables and local seed data; the full module follows
// in its build step (see README.md). Talks to other modules only through their `api` packages.

plugins {
    `java-library`
}

dependencies {
    implementation(project(":shared"))
    runtimeOnly("org.postgresql:postgresql")
}
