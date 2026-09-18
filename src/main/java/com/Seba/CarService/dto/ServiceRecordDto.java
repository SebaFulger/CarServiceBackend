package com.Seba.CarService.dto;

import java.time.LocalDate;

public class ServiceRecordDto {
    private Long id;
    private String description;
    private LocalDate serviceDate;
    private int km;
    private double cost;
    private Long carId;
    private Long mechanicId;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public LocalDate getServiceDate() { return serviceDate; }
    public void setServiceDate(LocalDate serviceDate) { this.serviceDate = serviceDate; }

    public int getKm() { return km; }
    public void setKm(int km) { this.km = km; }

    public double getCost() { return cost; }
    public void setCost(double cost) { this.cost = cost; }

    public Long getCarId() { return carId; }
    public void setCarId(Long carId) { this.carId = carId; }

    public Long getMechanicId() { return mechanicId; }
    public void setMechanicId(Long mechanicId) { this.mechanicId = mechanicId; }
}