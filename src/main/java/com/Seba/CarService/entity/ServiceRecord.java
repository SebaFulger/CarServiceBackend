package com.Seba.CarService.entity;


import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import java.time.LocalDate;
import com.Seba.CarService.entity.Car;
import jakarta.persistence.ManyToOne;

@Entity
public class ServiceRecord {
    @Id
    @GeneratedValue
    private Long id;
    private String description;
    private LocalDate serviceDate;
    private int km;
    private double cost;

    public Long getId(){
        return id;
    }

    public String getDescription(){
        return description;
    }
    public void setDescription(String newDescription){
        this.description=newDescription;
    }

    public LocalDate getServiceDate() {
        return serviceDate;
    }
    public void setServiceDate(LocalDate newServiceDate){
        this.serviceDate=newServiceDate;
    }

    public int getKm(){
        return km;
    }

    public void setKm(int newKm){
        this.km=newKm;
    }

    public double getCost() {
        return cost;
    }

    public void setCost(double cost) {
        this.cost = cost;
    }


    @ManyToOne
    private Car car;

    public Car getCar(){
        return car;
    }

    public void setCar(Car car){
        this.car=car;
    }

    @ManyToOne
    private Mechanic mechanic;

    public Mechanic getMechanic(){
        return mechanic;
    }

    public void setMechanic(Mechanic mechanic){
        this.mechanic=mechanic;
    }
}
