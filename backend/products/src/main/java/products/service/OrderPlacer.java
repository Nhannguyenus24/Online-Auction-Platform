package products.service;

import java.math.BigDecimal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.auction.entities.database.Product;
import com.auction.entities.record.ImageRowRecord;

import products.repository.OrderRepository;
import products.repository.ProductRepository;
import reactor.core.publisher.Mono;

/** Creates the order of a sold product, with its chat. Call inside the transaction that sells it. */
@Component
class OrderPlacer {
    private static final Logger log = LoggerFactory.getLogger(OrderPlacer.class);

    private final ProductRepository productRepository;
    private final OrderRepository orderRepository;

    OrderPlacer(ProductRepository productRepository, OrderRepository orderRepository) {
        this.productRepository = productRepository;
        this.orderRepository = orderRepository;
    }

    /** @return the id of the new order */
    Mono<Integer> place(Product product, int buyerId, BigDecimal amount) {
        return orderRepository.createOrder(product.getId(), buyerId, product.getSellerId(), amount)
            .then(orderRepository.lastInsertId())
            .flatMap(orderId -> createConversation(product, buyerId, amount, orderId).thenReturn(orderId));
    }

    private Mono<Void> createConversation(Product product, int buyerId, BigDecimal amount, int orderId) {
        // One at a time: they share the transaction's connection
        return productRepository.getUserFullName(buyerId).defaultIfEmpty("Buyer")
            .flatMap(buyerName -> productRepository.getUserFullName(product.getSellerId()).defaultIfEmpty("Seller")
                .flatMap(sellerName -> productRepository.getProductImages(product.getId())
                    .filter(ImageRowRecord::is_primary)
                    .map(ImageRowRecord::url)
                    .next()
                    .defaultIfEmpty("")
                    .flatMap(image -> orderRepository.createConversation(
                        String.valueOf(orderId), String.valueOf(product.getSellerId()), sellerName,
                        String.valueOf(buyerId), buyerName, product.getTitle(), image, amount))))
            // A sale is worth more than its chat: a failed statement does not undo the transaction
            .onErrorResume(e -> {
                log.error("Order {} was created without a conversation: {}", orderId, e.getMessage(), e);
                return Mono.empty();
            });
    }
}
