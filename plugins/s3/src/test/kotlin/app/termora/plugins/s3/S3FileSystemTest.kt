package app.termora.plugins.s3

import app.termora.randomUUID
import app.termora.transfer.PathWalker
import io.minio.MakeBucketArgs
import io.minio.MinioClient
import io.minio.PutObjectArgs
import org.apache.commons.io.file.PathVisitor
import org.testcontainers.containers.GenericContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import kotlin.io.path.absolutePathString
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

@Testcontainers
class S3FileSystemTest {

    private val ak = randomUUID()
    private val sk = randomUUID()

    @Container
    private val s3: GenericContainer<*> = GenericContainer(
        "motoserver/moto:5.1.17@sha256:0361ac8f0cc6687dcf3835da1d60e31cf457fb0d49229d56586f2aa5c510f170"
    ).withExposedPorts(5000)

    @Test
    fun test() {
        val endpoint = "http://${s3.host}:${s3.getMappedPort(5000)}"
        val minioClient = MinioClient.builder()
            .endpoint(endpoint)
            .region("eu-central-1")
            .credentials(ak, sk)
            .build()

        for (i in 0 until 1) {
            val bucket = "bucket${i}"
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucket).region("eu-central-1").build())

            for (n in 0 until 1) {
                minioClient.putObject(
                    PutObjectArgs.builder().bucket(bucket)
                        .`object`("test1/test2/test3/file${n}")
                        .stream(ByteArrayInputStream("Hello 中国".toByteArray()), -1, 5 * 1024 * 1024)
                        .build()
                )
            }
        }

        val fileSystem = MyS3FileSystem(minioClient)
        var visited = 0
        val path = fileSystem.getPath("/")
        PathWalker.walkFileTree(path, object : PathVisitor {
            override fun preVisitDirectory(
                dir: Path,
                attrs: BasicFileAttributes
            ): FileVisitResult {
                println("preVisitDirectory: ${dir.absolutePathString()}")
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(
                file: Path,
                attrs: BasicFileAttributes
            ): FileVisitResult {
                assertEquals("Hello 中国", file.readText())
                file.writeText("test")
                assertEquals("test", file.readText())
                visited++
                println("visitFile: ${file.absolutePathString()}")
                return FileVisitResult.CONTINUE

            }

            override fun visitFileFailed(
                file: Path?,
                exc: IOException
            ): FileVisitResult {
                throw exc

            }

            override fun postVisitDirectory(
                dir: Path,
                exc: IOException?
            ): FileVisitResult {
                println("postVisitDirectory: ${dir.absolutePathString()}")
                return FileVisitResult.CONTINUE
            }

        })
        fileSystem.close()
        assertEquals(1, visited)
    }
}
