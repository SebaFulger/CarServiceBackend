package com.Seba.CarService.controller;

import java.util.List;
import java.util.Optional;

import com.Seba.CarService.dto.CarDto;
import com.Seba.CarService.repository.CarRepository;
import com.Seba.CarService.service.CarService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import com.Seba.CarService.entity.Car;


@RestController
@RequestMapping("/cars")
public class CarController {
    @Autowired
    private CarService carService;


    @GetMapping
    public List<CarDto> getAllCars() {
        return carService.getAllCars();
    }

    @GetMapping("/{id}")
    public ResponseEntity<CarDto> getCarById(@PathVariable Long id) {
        Optional<CarDto> car = carService.getCarDtoById(id);
        if (car.isPresent()) {
            return ResponseEntity.ok(car.get());
        } else
            return ResponseEntity.notFound().build();
    }

    @PostMapping
    public CarDto createCarDto(@RequestBody CarDto car) {
        return carService.createCarDto(car);
    }

    @PutMapping("/{id}")
    public ResponseEntity<CarDto> updateCarDto(@PathVariable Long id, @RequestBody CarDto newData) {
        Optional<Car> car = carService.getCarById(id);
        if (car.isPresent()) {
           CarDto updateCar= carService.updateCarDto(car.get(),newData);
            return ResponseEntity.ok(updateCar);

        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteCar(@PathVariable Long id){
        Optional<Car> car = carService.getCarById(id);
        if (car.isPresent()) {
            carService.deleteCar(id);
           return ResponseEntity.noContent().build();

        } else {
            return ResponseEntity.notFound().build();
        }

    }


}
