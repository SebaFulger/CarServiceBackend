package com.Seba.CarService.api;


import org.springframework.web.bind.annotation.*;

@RestController
public class MyFirstApi {
    private String
            messageee = "hello from SB";

    @GetMapping("/hello")
    public String sayHello() {
        return messageee;
    }

    @PutMapping("/hello")
    public String updateHello(@RequestBody String newMessage) {
messageee=newMessage;
        return "Update message: " + newMessage;
    }
}



