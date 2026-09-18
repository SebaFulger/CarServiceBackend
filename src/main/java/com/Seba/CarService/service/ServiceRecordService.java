package com.Seba.CarService.service;

import com.Seba.CarService.dto.ServiceRecordDto;
import com.Seba.CarService.entity.Car;
import com.Seba.CarService.entity.Mechanic;
import com.Seba.CarService.entity.ServiceRecord;
import com.Seba.CarService.repository.CarRepository;
import com.Seba.CarService.repository.MechanicRepository;
import com.Seba.CarService.repository.ServiceRecordRepository;
import org.springframework.beans.factory.annotation.Autowired;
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
        ServiceRecord serviceRecord = convertToEntity(dto);

        Car car = carRepository.findById(dto.getCarId()).orElseThrow();
        Mechanic mechanic = mechanicRepository.findById(dto.getMechanicId()).orElseThrow();

        serviceRecord.setCar(car);
        serviceRecord.setMechanic(mechanic);

        ServiceRecord saved = serviceRecordRepository.save(serviceRecord);
        return convertToDto(saved);
    }

    public ServiceRecordDto updateServiceRecord(ServiceRecord existingServiceRecord, ServiceRecordDto newData) {
        existingServiceRecord.setDescription(newData.getDescription());
        existingServiceRecord.setServiceDate(newData.getServiceDate());
        existingServiceRecord.setKm(newData.getKm());
        existingServiceRecord.setCost(newData.getCost());

        ServiceRecord saved = serviceRecordRepository.save(existingServiceRecord);
        return convertToDto(saved);
    }

    public void deleteServiceRecord(Long id) {
        serviceRecordRepository.deleteById(id);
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

    public List<ServiceRecordDto> getServiceRecordsByCarId(Long carId){
        List<ServiceRecord> records = serviceRecordRepository.findByCarId(carId);
        List<ServiceRecordDto> dtos = new ArrayList<>();
        for(ServiceRecord record: records){
            dtos.add(convertToDto(record));
        }
        return dtos;
    }
}