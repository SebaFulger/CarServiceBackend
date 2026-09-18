package com.Seba.CarService.repository;
import com.Seba.CarService.entity.Mechanic;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MechanicRepository  extends JpaRepository<Mechanic,Long> {
    Optional<Mechanic> findByUsername(String username);
}
