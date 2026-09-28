package com.Seba.CarService.dto;

import com.Seba.CarService.entity.Mechanic;

public class CarDto {
    private Long id;
    private String brand;
    private String model;
    private int year;
    private String licensePlate;
    private String owner;
    private String ownerPhone;
    private Long managedById;

    public Long getId(){
        return id;
    }
    public void setId(Long newId){
        this.id=newId;
    }

    public String getBrand(){
        return brand ;
    }
    public void setBrand(String newBrand){
        this.brand=newBrand;
    }

    public String getModel(){
        return model;
    }
    public void setModel(String newModel){
        this.model=newModel;
    }

    public int getYear(){
        return year;
    }
    public void setYear(int newYear){
        this.year=newYear;
    }

    public String getLicensePlate(){
        return licensePlate;
    }
    public void setLicensePlate(String newLicensePlate){
        this.licensePlate=newLicensePlate;
    }

    public String getOwner() {
        return owner;
    }
    public void setOwner(String newOwner){
        this.owner=newOwner;
    }

    public String getOwnerPhone() {
        return ownerPhone;
    }
    public void setOwnerPhone(String ownerPhone) {
        this.ownerPhone = ownerPhone;
    }

    public Long getManagedById(){
        return managedById;
    }
    public void setManagedById(Long newManagedById){
        this.managedById= newManagedById;
    }
}
