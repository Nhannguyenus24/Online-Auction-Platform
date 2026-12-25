package products.service;

import java.math.BigDecimal;

import org.springframework.stereotype.Component;

import com.auction.entities.database.Product;
import com.auction.entities.record.ImageRowRecord;

import products.repository.OrderRepository;
import products.repository.ProductRepository;
import reactor.core.publisher.Mono;

/**
 * Creates the order of a sold product. Call inside the transaction that sells it.
 * The chat service opens the conversation when it hears about the order.
 */
@Component
class OrderPlacer {
    private final ProductRepository productRepository;
    private final OrderRepository orderRepository;
    private final AuctionEvents events;

    OrderPlacer(ProductRepository productRepository, OrderRepository orderRepository, AuctionEvents events) {
        this.productRepository = productRepository;
        this.orderRepository = orderRepository;
        this.events = events;
    }

    /** @return the id of the new order */
    Mono<Integer> place(Product product, int buyerId, BigDecimal amount) {
        return orderRepository.createOrder(product.getId(), buyerId, product.getSellerId(), amount)
            .then(orderRepository.lastInsertId())
            .flatMap(orderId -> announce(product, buyerId, amount, orderId).thenReturn(orderId));
    }

    private Mono<Void> announce(Product product, int buyerId, BigDecimal amount, int orderId) {
        // One at a time: they share the transaction's connection
        return productRepository.getUserFullName(buyerId).defaultIfEmpty("Buyer")
            .flatMap(buyerName -> productRepository.getUserFullName(product.getSellerId()).defaultIfEmpty("Seller")
                .flatMap(sellerName -> productRepository.getProductImages(product.getId())
                    .filter(ImageRowRecord::is_primary)
                    .map(ImageRowRecord::url)
                    .next()
                    .defaultIfEmpty("")
                    .flatMap(image -> events.orderCreated(new AuctionEvents.OrderCreated(orderId,
                        product.getSellerId(), sellerName, buyerId, buyerName, product.getTitle(), image, amount)))));
    }
}
