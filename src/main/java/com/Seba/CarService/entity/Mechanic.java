package com.Seba.CarService.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
@Entity
public class Mechanic {
    @Id
    @GeneratedValue
    private Long id;
    private String name;
    private String username;
    private String password;


    public Long getId(){
        return id;
    }

    public String getName(){
        return name;
    }
    public void setName(String newName){
        this.name=newName;
    }

    public String getUsername(){
        return username;
    }
    public void setUsername(String newUsername) {
        this.username = newUsername;
    }

    public String getPassword() {
        return password;
    }
    public void setPassword(String password) {
        this.password = password;
    }
}
