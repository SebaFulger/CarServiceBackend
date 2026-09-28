package com.Seba.CarService.service;


import com.Seba.CarService.dto.CarDto;
import com.Seba.CarService.entity.Car;
import com.Seba.CarService.entity.Mechanic;
import com.Seba.CarService.repository.CarRepository;
import com.Seba.CarService.repository.MechanicRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class CarService {
    @Autowired
    private CarRepository carRepository;
    @Autowired
    private MechanicRepository mechanicRepository;

    public List<CarDto> getAllCars() {
        Mechanic currentMechanic = getCurrentMechanic();
        List<Car> cars = carRepository.findByManagedById(currentMechanic.getId());
        List<CarDto> dtos = new ArrayList<>();
        for (Car car : cars) {
            dtos.add(convertToDto(car));
        }
        return dtos;
    }
    public Optional<Car> getCarById(Long id){
        return carRepository.findById(id);
    }

    public Optional<CarDto> getCarDtoById(Long id) {
        Optional<Car> car = carRepository.findById(id);
        if (car.isPresent()) {
            Mechanic currentMechanic = getCurrentMechanic();
            if (!car.get().getManagedBy().getId().equals(currentMechanic.getId())) {
                return Optional.empty();
            }
            return Optional.of(convertToDto(car.get()));
        } else {
            return Optional.empty();
        }
    }


    public Car createCar(Car car) {
        Car savedCar = carRepository.save(car);
        return savedCar;

    }
    public CarDto createCarDto(CarDto dto){
        Car car=convertToEntity(dto);
        Mechanic currentMechanic = getCurrentMechanic();
        car.setManagedBy(currentMechanic);
        Car savedCar=carRepository.save(car);
        return convertToDto(savedCar);
    }


    public Car updateCar(Car existingCar, Car newData) {
        existingCar.setBrand(newData.getBrand());
        existingCar.setModel(newData.getModel());
        existingCar.setYear(newData.getYear());
        existingCar.setLicensePlate(newData.getLicensePlate());

        return carRepository.save(existingCar);
    }
    public Optional <CarDto> updateCarDto(Car existingCar,CarDto newData){
        Mechanic currentMechanic=getCurrentMechanic();
        if(!existingCar.getManagedBy().getId().equals(currentMechanic.getId())){
            return Optional.empty();
        }
        existingCar.setBrand(newData.getBrand());
        existingCar.setModel(newData.getModel());
        existingCar.setYear(newData.getYear());
        existingCar.setLicensePlate(newData.getLicensePlate());
        existingCar.setOwner(newData.getOwner());
        existingCar.setOwnerPhone(newData.getOwnerPhone());

        Car savedCar=carRepository.save(existingCar);
        return Optional.of(convertToDto(savedCar));
    }

    public boolean deleteCar(Long id) {
        Optional<Car> car = carRepository.findById(id);
        if (car.isEmpty()) {
            return false;
        }

        Mechanic currentMechanic = getCurrentMechanic();
        if (!car.get().getManagedBy().getId().equals(currentMechanic.getId())) {
            return false;
        }
        carRepository.deleteById(id);
        return true;
    }


    private CarDto convertToDto(Car car) {
        CarDto dto = new CarDto();
        dto.setId(car.getId()) ;
        dto.setBrand(car.getBrand());
        dto.setModel( car.getModel());
        dto.setYear(car.getYear());
        dto.setLicensePlate( car.getLicensePlate());
        dto.setOwner(car.getOwner());
        dto.setOwnerPhone(car.getOwnerPhone());
        dto.setManagedById(car.getManagedBy().getId());
        return dto;
    }

    private Car convertToEntity(CarDto dto){
        Car car= new Car();
        car.setBrand(dto.getBrand());
        car.setModel(dto.getModel());
        car.setYear(dto.getYear());
        car.setLicensePlate(dto.getLicensePlate());
        car.setOwner(dto.getOwner());
        car.setOwnerPhone(dto.getOwnerPhone());
        return car;

    }

    private Mechanic getCurrentMechanic() {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        return mechanicRepository.findByUsername(username).orElseThrow();
    }
}

