## Why

- A Dockerfile that starts the JVM through a shell makes the shell PID 1. The SIGTERM that the container platform sends then does not reach the JVM, and requests are cut off. Here `java` is PID 1.
- A fixed `-Xmx` must be changed together with the memory limit of the service. Here the heap is a share of that limit.
- When only the deployment builds the image, a packaging error shows up there. Here `check` builds the image, without a Docker daemon.
- A base image tag can move to another image between two builds. Here the base image is pinned by digest, so the same inputs give the same image.

## Usage

Apply `conventions.container-image` next to the Shadow plugin, `alias(conventions.plugins.shadow)`, in the module that runs as the service. It applies [`conventions.application`](conventions.application.md) and packages its fat JAR as `/app/app.jar`, so `mergeServiceFiles` must stay enabled. The `containerImage` extension belongs to that module only:

| Setting | Default |
| --- | --- |
| `mainClass` | required; also the default `mainClass` of `applicationConventions`, and not needed if that is set |
| `baseImage` | `eclipse-temurin:25-jre-alpine` with a digest; any image with `java` on its path, which must end with `@sha256:<digest>`. Set it when the Java toolchain is newer than 25 |
| `imageName` | not set; the registry path without a tag, such as `registry.example/team/service`, in lowercase after the host. Only the push needs it |
| `port` | `8080`; the port that the image exposes. It does not configure the server |
| `jvmFlags` | `-XX:MaxRAMPercentage=50.0`; `jvmFlags.add(...)` keeps it, and `jvmFlags = listOf(...)` replaces it |

`buildContainerImage` writes `build/container-image/image.tar`, which `docker load` reads. `check` runs it. The first build pulls the base image into the Gradle user home; after that the task also works with `--offline`. The build cache can restore the tar.

`pushContainerImage` pushes the image with two tags: the full SHA of the `HEAD` commit, and `latest`. It does not check for uncommitted changes, so push from a clean checkout:

```shell
./gradlew pushContainerImage
```

Credentials come from `~/.docker/config.json` and the credential helpers that it names, or from the default credentials of the cloud provider, if Jib supports them. A registry on `localhost` can use plain HTTP only if the base image comes from `localhost` too. The image is for `linux/amd64`.
