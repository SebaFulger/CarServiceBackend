package com.Seba.CarService.repository;
import com.Seba.CarService.entity.Car;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

//JpaRepository is a Spring Data interface

public interface CarRepository extends JpaRepository<Car, Long> {
    List<Car> findByManagedById(Long mechanicId);

}
