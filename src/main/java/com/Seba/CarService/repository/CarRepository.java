package com.Seba.CarService.repository;
import com.Seba.CarService.entity.Car;
import org.springframework.data.jpa.repository.JpaRepository;

//JpaRepository is a Spring Data interface

public interface CarRepository extends JpaRepository<Car, Long> {

}
