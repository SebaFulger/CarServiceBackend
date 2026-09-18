package com.Seba.CarService.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import com.Seba.CarService.entity.ServiceRecord;

import java.util.List;

public interface ServiceRecordRepository extends JpaRepository<ServiceRecord,Long> {
    List<ServiceRecord> findByCarId(Long carId);
    }
