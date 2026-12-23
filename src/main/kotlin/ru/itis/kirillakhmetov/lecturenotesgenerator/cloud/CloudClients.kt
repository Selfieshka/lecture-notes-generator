package ru.itis.kirillakhmetov.lecturenotesgenerator.cloud

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.sqs.SqsClient
import tech.ydb.auth.AuthIdentity
import tech.ydb.auth.iam.CloudAuthHelper
import tech.ydb.core.grpc.GrpcTransport
import tech.ydb.query.QueryClient
import java.time.Duration

@Configuration(proxyBeanMethods = false)
@Profile("cloud")
@EnableConfigurationProperties(CloudProperties::class)
class CloudClients(private val properties: CloudProperties) {
    @Bean
    fun ydbTransport(): GrpcTransport {
        val transport = GrpcTransport.forConnectionString(properties.ydb.connectionString)
        if (properties.ydb.anonymousCredentials != "1") {
            transport.withAuthProvider(CloudAuthHelper.getMetadataAuthProvider())
        }
        return transport.build()
    }

    @Bean
    fun ydbQueryClient(transport: GrpcTransport): QueryClient = QueryClient.newClient(transport).build()

    @Bean
    @ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
    fun workerIamIdentity(): AuthIdentity = CloudAuthHelper.getMetadataAuthProvider().createAuthIdentity()

    @Bean
    fun awsCredentialsProvider(): StaticCredentialsProvider =
        StaticCredentialsProvider.create(AwsBasicCredentials.create(properties.accessKey, properties.secretKey))

    @Bean
    fun ymqClient(credentials: StaticCredentialsProvider): SqsClient = SqsClient.builder()
        .endpointOverride(properties.queue.endpoint)
        .region(Region.of(properties.region))
        .credentialsProvider(credentials)
        .httpClientBuilder(UrlConnectionHttpClient.builder().connectionTimeout(Duration.ofSeconds(2)))
        .overrideConfiguration { it.apiCallTimeout(Duration.ofSeconds(5)) }
        .build()
}
