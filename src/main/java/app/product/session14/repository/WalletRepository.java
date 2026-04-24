package app.product.session14.repository;

import app.product.session14.model.entity.Wallet;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * ✅ WalletRepository - DAO for Wallet entity
 */
@Repository
public interface WalletRepository extends JpaRepository<Wallet, Long> {

    /**
     * Find wallet by customer ID
     */
    Optional<Wallet> findByCustomerId(Long customerId);
}
