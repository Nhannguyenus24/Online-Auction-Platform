package products.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.server.GlobalServerInterceptor;

import com.auction.grpc.InternalAuth;

import io.grpc.ServerInterceptor;

@Configuration
public class InternalAuthConfig {

    @Bean
    @GlobalServerInterceptor
    ServerInterceptor internalAuth(@Value("${grpc.internal-token}") String token) {
        return InternalAuth.server(token);
    }
}
