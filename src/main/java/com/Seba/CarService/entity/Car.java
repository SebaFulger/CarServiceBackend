package com.Seba.CarService.entity;
import jakarta.persistence.*;


@Entity  // comanda sa se faca maparea in DB
public class Car {
    @Id // face Id primary key
    @GeneratedValue  // autogenereaza id-uri
    private Long id; //private long id (primitive) instead of private Long id (wrapper object) — which I mentioned earlier. This will still function fine for now, so it's not blocking you. But it's worth understanding the tradeoff: with primitive long, a car that hasn't been saved yet defaults to id = 0, which looks like a real id rather than "no id yet." With Long, an unsaved car's id is genuinely null
    private String brand;
    private String model;
    private int year;
    private String licensePlate;
    private String owner;
    private String ownerPhone;
    @ManyToOne
    private Mechanic managedBy;

    public Long getId(){
        return id;
    }

    public String getBrand(){
        return brand;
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

    public String getOwner(){
        return  owner;
    }
    public void setOwner(String newOwner){
        this.owner=newOwner;
    }

    public String getOwnerPhone(){
        return ownerPhone;
    }
    public void setOwnerPhone(String newOwnerPhone){
        this.ownerPhone=newOwnerPhone;
    }

    public Mechanic getManagedBy(){
        return managedBy;
    }
    public void setManagedBy(Mechanic newManageBy){
        this.managedBy=newManageBy;
    }


}
