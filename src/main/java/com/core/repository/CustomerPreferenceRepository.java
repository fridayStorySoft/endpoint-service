package com.core.repository;

import com.core.entity.CustomerPreference;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CustomerPreferenceRepository extends JpaRepository<CustomerPreference, Integer> {
}
