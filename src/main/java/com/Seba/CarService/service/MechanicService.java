package com.Seba.CarService.service;

import com.Seba.CarService.dto.MechanicCreateDto;
import com.Seba.CarService.dto.MechanicDto;
import com.Seba.CarService.entity.Mechanic;
import com.Seba.CarService.repository.MechanicRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class MechanicService {
    @Autowired
    private MechanicRepository mechanicRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    public List<MechanicDto> getAllMechanic() {
        List<Mechanic> mechanics = mechanicRepository.findAll();
        List<MechanicDto> dtos = new ArrayList<>();
        for (Mechanic mechanic : mechanics) {
            dtos.add(convertToDto(mechanic));
        }
        return dtos;
    }

    public MechanicDto getMechanicDtoById(Long id) {
        Mechanic mechanic = mechanicRepository.findById(id).orElse(null);
        return mechanic != null ? convertToDto(mechanic) : null;
    }

    public Optional<Mechanic> getMechanicById(Long id) {
        return mechanicRepository.findById(id);
    }

    public MechanicDto createMechanic(MechanicCreateDto dto) {
        Mechanic mechanic = convertToEntity(dto);
        String encryptedPassword = passwordEncoder.encode(mechanic.getPassword());
        mechanic.setPassword(encryptedPassword);
        Mechanic savedMechanic = mechanicRepository.save(mechanic);
        return convertToDto(savedMechanic);
    }

    public MechanicDto updateMechanic(Mechanic existingMechanic, MechanicDto newData) {
        existingMechanic.setName(newData.getName());
        existingMechanic.setUsername(newData.getUsername());
        Mechanic savedMechanic = mechanicRepository.save(existingMechanic);
        return convertToDto(savedMechanic);
    }

    public void deleteMechanic(Long id) {
        mechanicRepository.deleteById(id);
    }

    public MechanicDto convertToDto(Mechanic mechanic) {
        MechanicDto dto = new MechanicDto();
        dto.setId(mechanic.getId());
        dto.setName(mechanic.getName());
        dto.setUsername(mechanic.getUsername());
        return dto;
    }

    private Mechanic convertToEntity(MechanicCreateDto dto) {
        Mechanic mechanic = new Mechanic();
        mechanic.setName(dto.getName());
        mechanic.setUsername(dto.getUsername());
        mechanic.setPassword(dto.getPassword());
        return mechanic;
    }
}