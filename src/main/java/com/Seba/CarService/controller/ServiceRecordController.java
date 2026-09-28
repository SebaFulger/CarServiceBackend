package com.Seba.CarService.controller;

import com.Seba.CarService.dto.ServiceRecordDto;
import com.Seba.CarService.entity.ServiceRecord;
import com.Seba.CarService.service.ServiceRecordService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping("/service-records")
public class ServiceRecordController {
    @Autowired
    private ServiceRecordService serviceRecordService;

    @GetMapping
    public List<ServiceRecordDto> getAllServiceRecords() {
        return serviceRecordService.getAllServiceRecord();
    }

    @GetMapping("/{id}")
    public ResponseEntity<ServiceRecordDto> getServiceRecordById(@PathVariable Long id) {
        Optional<ServiceRecord> serviceRecord = serviceRecordService.getServiceRecordById(id);
        if (serviceRecord.isPresent()) {
            return ResponseEntity.ok(serviceRecordService.convertToDto(serviceRecord.get()));
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/by-car/{carId}")
    public List<ServiceRecordDto> getServiceRecordsByCarId(@PathVariable Long carId){
        return serviceRecordService.getServiceRecordsByCarId(carId);
    }

    @PostMapping
    public ServiceRecordDto createServiceRecord(@RequestBody ServiceRecordDto dto) {
        return serviceRecordService.createServiceRecord(dto);
    }

    @PutMapping("/{id}")
    public ResponseEntity<ServiceRecordDto> updateServiceRecord(@PathVariable Long id, @RequestBody ServiceRecordDto newData) {
        Optional<ServiceRecord> serviceRecord = serviceRecordService.getServiceRecordById(id);
        if (serviceRecord.isPresent()) {
            Optional<ServiceRecordDto> updated = serviceRecordService.updateServiceRecord(serviceRecord.get(), newData);
            if (updated.isPresent()) {
                return ResponseEntity.ok(updated.get());
            } else {
                return ResponseEntity.notFound().build();
            }
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteServiceRecord(@PathVariable Long id) {
        boolean deleted = serviceRecordService.deleteServiceRecord(id);
        if (deleted) {
            return ResponseEntity.noContent().build();
        } else {
            return ResponseEntity.notFound().build();
        }
    }
}
