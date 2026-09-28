package com.Seba.CarService.service;

import com.Seba.CarService.dto.ServiceRecordDto;
import com.Seba.CarService.entity.Car;
import com.Seba.CarService.entity.Mechanic;
import com.Seba.CarService.entity.ServiceRecord;
import com.Seba.CarService.exception.UnauthorizedException;
import com.Seba.CarService.repository.CarRepository;
import com.Seba.CarService.repository.MechanicRepository;
import com.Seba.CarService.repository.ServiceRecordRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class ServiceRecordService {
    @Autowired
    private ServiceRecordRepository serviceRecordRepository;
    @Autowired
    private CarRepository carRepository;
    @Autowired
    private MechanicRepository mechanicRepository;

    public List<ServiceRecordDto> getAllServiceRecord() {
        List<ServiceRecord> records = serviceRecordRepository.findAll();
        List<ServiceRecordDto> dtos = new ArrayList<>();
        for (ServiceRecord record : records) {
            dtos.add(convertToDto(record));
        }
        return dtos;
    }

    public Optional<ServiceRecord> getServiceRecordById(Long id) {
        return serviceRecordRepository.findById(id);
    }

    public ServiceRecordDto createServiceRecord(ServiceRecordDto dto) {
        Car car = carRepository.findById(dto.getCarId()).orElseThrow();

        Mechanic currentMechanic = getCurrentMechanic();
        if (!car.getManagedBy().getId().equals(currentMechanic.getId())) {
            throw new UnauthorizedException("Not authorized to add service records to this car");
        }

        ServiceRecord serviceRecord = convertToEntity(dto);
        Mechanic mechanic = currentMechanic;

        serviceRecord.setCar(car);
        serviceRecord.setMechanic(mechanic);

        ServiceRecord saved = serviceRecordRepository.save(serviceRecord);
        return convertToDto(saved);
    }

    public Optional<ServiceRecordDto> updateServiceRecord(ServiceRecord existingServiceRecord, ServiceRecordDto newData) {
        Mechanic currentMechanic = getCurrentMechanic();
        if (!existingServiceRecord.getCar().getManagedBy().getId().equals(currentMechanic.getId())) {
            return Optional.empty();
        }

        existingServiceRecord.setDescription(newData.getDescription());
        existingServiceRecord.setServiceDate(newData.getServiceDate());
        existingServiceRecord.setKm(newData.getKm());
        existingServiceRecord.setCost(newData.getCost());

        ServiceRecord saved = serviceRecordRepository.save(existingServiceRecord);
        return Optional.of(convertToDto(saved));
    }

    public boolean deleteServiceRecord(Long id) {
        Optional<ServiceRecord> record = serviceRecordRepository.findById(id);
        if (record.isEmpty()) {
            return false;
        }

        Mechanic currentMechanic = getCurrentMechanic();
        if (!record.get().getCar().getManagedBy().getId().equals(currentMechanic.getId())) {
            return false;
        }

        serviceRecordRepository.deleteById(id);
        return true;
    }

    public ServiceRecordDto convertToDto(ServiceRecord record) {
        ServiceRecordDto dto = new ServiceRecordDto();
        dto.setId(record.getId());
        dto.setDescription(record.getDescription());
        dto.setServiceDate(record.getServiceDate());
        dto.setKm(record.getKm());
        dto.setCost(record.getCost());
        dto.setCarId(record.getCar().getId());
        dto.setMechanicId(record.getMechanic().getId());
        return dto;
    }

    private ServiceRecord convertToEntity(ServiceRecordDto dto) {
        ServiceRecord record = new ServiceRecord();
        record.setDescription(dto.getDescription());
        record.setServiceDate(dto.getServiceDate());
        record.setKm(dto.getKm());
        record.setCost(dto.getCost());
        return record;
    }

    public List<ServiceRecordDto> getServiceRecordsByCarId(Long carId) {
        Mechanic currentMechanic = getCurrentMechanic();
        Car car = carRepository.findById(carId).orElseThrow();
        if (!car.getManagedBy().getId().equals(currentMechanic.getId())) {
            return new ArrayList<>();
        }

        List<ServiceRecord> records = serviceRecordRepository.findByCarId(carId);
        List<ServiceRecordDto> dtos = new ArrayList<>();
        for (ServiceRecord record : records) {
            dtos.add(convertToDto(record));
        }
        return dtos;
    }

    private Mechanic getCurrentMechanic() {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        return mechanicRepository.findByUsername(username).orElseThrow();
    }
}