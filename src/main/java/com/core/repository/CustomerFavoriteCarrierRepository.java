package com.core.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
@RequiredArgsConstructor
public class CustomerFavoriteCarrierRepository {

    private final JdbcTemplate jdbc;

    public List<Integer> carrierIds(Integer customerId) {
        return jdbc.queryForList("""
                SELECT carrier_user_id FROM customer_favorite_carriers
                WHERE customer_user_id = ? ORDER BY created_at DESC, carrier_user_id
                """, Integer.class, customerId);
    }

    public boolean exists(Integer customerId, Integer carrierId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM customer_favorite_carriers WHERE customer_user_id = ? AND carrier_user_id = ?)
                """, Boolean.class, customerId, carrierId));
    }

    public void add(Integer customerId, Integer carrierId) {
        jdbc.update("""
                INSERT INTO customer_favorite_carriers (customer_user_id, carrier_user_id) VALUES (?, ?)
                ON CONFLICT (customer_user_id, carrier_user_id) DO NOTHING
                """, customerId, carrierId);
    }

    public void remove(Integer customerId, Integer carrierId) {
        jdbc.update("DELETE FROM customer_favorite_carriers WHERE customer_user_id = ? AND carrier_user_id = ?", customerId, carrierId);
    }
}
