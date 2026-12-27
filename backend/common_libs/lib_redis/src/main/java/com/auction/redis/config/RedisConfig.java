package com.auction.redis.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.core.ReactiveRedisTemplate;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Redis Configuration for Reactive/WebFlux applications
 * Provides ReactiveRedisTemplate with JSON serialization support
 * Create by Nhan Nguyen on 2025-12-1
 */
@Configuration
public class RedisConfig {

    /**
     * Creates ObjectMapper configured for Redis serialization
     * 
     * @return configured ObjectMapper
     */
    @Bean
    @Qualifier("redisObjectMapper")
    public ObjectMapper redisObjectMapper() {
        return JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
            .build();
    }

    /**
     * Creates ReactiveRedisTemplate for String keys and Object values
     * Uses JSON serialization for values
     * 
     * @param connectionFactory the reactive Redis connection factory
     * @param redisObjectMapper the object mapper for JSON serialization
     * @return configured ReactiveRedisTemplate
     */
    @Bean
    public ReactiveRedisTemplate<String, Object> reactiveRedisTemplate(
            ReactiveRedisConnectionFactory connectionFactory,
            @Qualifier("redisObjectMapper") ObjectMapper redisObjectMapper) {
        
        // String serializer for keys
        StringRedisSerializer keySerializer = new StringRedisSerializer();
        
        // JSON serializer for values
        JacksonJsonRedisSerializer<Object> valueSerializer =
            new JacksonJsonRedisSerializer<>(redisObjectMapper, Object.class);
        
        // Build serialization context
        RedisSerializationContext<String, Object> serializationContext = 
            RedisSerializationContext.<String, Object>newSerializationContext()
                .key(keySerializer)
                .value(valueSerializer)
                .hashKey(keySerializer)
                .hashValue(valueSerializer)
                .build();
        
        return new ReactiveRedisTemplate<>(connectionFactory, serializationContext);
    }

    /**
     * Creates ReactiveRedisTemplate for String keys and String values
     * Useful for simple string operations
     * 
     * @param connectionFactory the reactive Redis connection factory
     * @return configured ReactiveRedisTemplate for strings
     */
    @Bean
    public ReactiveRedisTemplate<String, String> reactiveStringRedisTemplate(
            ReactiveRedisConnectionFactory connectionFactory) {
        
        StringRedisSerializer serializer = new StringRedisSerializer();
        
        RedisSerializationContext<String, String> serializationContext = 
            RedisSerializationContext.<String, String>newSerializationContext()
                .key(serializer)
                .value(serializer)
                .hashKey(serializer)
                .hashValue(serializer)
                .build();
        
        return new ReactiveRedisTemplate<>(connectionFactory, serializationContext);
    }
}
