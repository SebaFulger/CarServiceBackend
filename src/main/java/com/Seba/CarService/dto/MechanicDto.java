package com.Seba.CarService.dto;

public class MechanicDto {
    private Long id;
    private String name;
    private String username;


    public void setId(Long id) {
        this.id = id;
    }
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

}
