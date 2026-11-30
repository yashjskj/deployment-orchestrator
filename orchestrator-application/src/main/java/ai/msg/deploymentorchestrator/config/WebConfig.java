package ai.msg.deploymentorchestrator.config;

import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.io.HttpClientConnectionManager;
import org.apache.hc.client5.http.ssl.NoopHostnameVerifier;
import org.apache.hc.client5.http.ssl.SSLConnectionSocketFactory;
import org.apache.hc.client5.http.ssl.SSLConnectionSocketFactoryBuilder;
import org.apache.hc.core5.http.io.SocketConfig;
import org.apache.hc.core5.ssl.SSLContextBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import javax.net.ssl.SSLContext;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.List;


/**
 * HTTP client and CORS.
 *
 * The RestTemplate trusts all certificates and skips hostname verification because the internal
 * Jenkins presents a self-signed certificate. That is a real tradeoff, not an oversight: it is
 * scoped to this one client bean, which is only ever pointed at {@code orchestrator.jenkins.url}.
 * If Jenkins ever gets a trusted certificate, delete the SSL context and the rest still works.
 *
 * Curl steps do not go through this client — they run the curl binary, and their TLS behaviour is
 * whatever the pasted command asks for.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /**
     * In dev and in the container the frontend proxies {@code /api} so requests are same-origin
     * and CORS never applies. It matters only if the backend is exposed directly to a browser on
     * another origin, which is why this is a configurable list rather than a permanent wildcard.
     */
    @Value("${orchestrator.web.allowed-origin-patterns:*}")
    private List<String> allowedOriginPatterns;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns(allowedOriginPatterns.toArray(String[]::new))
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                // The session token travels in the Authorization header, not a cookie, so
                // credentialed cross-origin requests are not needed.
                .allowCredentials(false)
                .maxAge(3600);
    }

    @Bean
    @Primary
    public RestTemplate restTemplate() throws Exception {
        SSLContext sslContext = SSLContextBuilder.create()
                .loadTrustMaterial((X509Certificate[] chain, String authType) -> true)
                .build();

        SSLConnectionSocketFactory sslSocketFactory = SSLConnectionSocketFactoryBuilder.create()
                .setSslContext(sslContext)
                .setHostnameVerifier(NoopHostnameVerifier.INSTANCE)
                .build();

        HttpClientConnectionManager connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
                .setSSLSocketFactory(sslSocketFactory)
                // Spring Framework 7 dropped HttpComponentsClientHttpRequestFactory#setConnectTimeout;
                // the connect timeout belongs to the connection manager's ConnectionConfig now.
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(Timeout.ofSeconds(12))
                        .build())
                .setDefaultSocketConfig(SocketConfig.custom()
                        .setSoTimeout(Timeout.ofSeconds(60))
                        .build())
                .setMaxConnTotal(100)
                .setMaxConnPerRoute(50)
                .build();

        CloseableHttpClient httpClient = HttpClients.custom()
                .setConnectionManager(connectionManager)
                .build();

        HttpComponentsClientHttpRequestFactory factory = new HttpComponentsClientHttpRequestFactory(httpClient);
        factory.setConnectionRequestTimeout(Duration.ofSeconds(12));
        return new RestTemplate(factory);
    }

    /** Jira carries a secret API token, so it uses the platform trust store and normal hostname checks. */
    @Bean("jiraRestTemplate")
    public RestTemplate jiraRestTemplate() {
        return new RestTemplate();
    }
}
