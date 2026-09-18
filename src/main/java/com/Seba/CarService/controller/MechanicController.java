package com.Seba.CarService.controller;

import java.util.List;
import java.util.Optional;
import com.Seba.CarService.dto.MechanicCreateDto;
import com.Seba.CarService.dto.MechanicDto;
import com.Seba.CarService.entity.Mechanic;
import com.Seba.CarService.service.MechanicService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/mechanics")
public class MechanicController {
    @Autowired
    private MechanicService mechanicService;

    @GetMapping
    public List<MechanicDto> getAllMechanics() {
        return mechanicService.getAllMechanic();
    }

    @GetMapping("/{id}")
    public ResponseEntity<MechanicDto> getMechanicById(@PathVariable Long id) {
        Optional<Mechanic> mechanic = mechanicService.getMechanicById(id);
        if (mechanic.isPresent()) {
            return ResponseEntity.ok(mechanicService.convertToDto(mechanic.get()));        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @PostMapping
    public MechanicDto createMechanic(@RequestBody MechanicCreateDto dto) {
        return mechanicService.createMechanic(dto);
    }

    @PutMapping("/{id}")
    public ResponseEntity<MechanicDto> updateMechanic(@PathVariable Long id, @RequestBody MechanicDto newData) {
        Optional<Mechanic> mechanic = mechanicService.getMechanicById(id);
        if (mechanic.isPresent()) {
            MechanicDto updatedMechanic = mechanicService.updateMechanic(mechanic.get(), newData);
            return ResponseEntity.ok(updatedMechanic);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteMechanic(@PathVariable Long id) {
        Optional<Mechanic> mechanic = mechanicService.getMechanicById(id);
        if (mechanic.isPresent()) {
            mechanicService.deleteMechanic(id);
            return ResponseEntity.noContent().build();
        } else {
            return ResponseEntity.notFound().build();
        }
    }
}