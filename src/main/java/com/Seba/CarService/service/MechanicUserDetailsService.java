package com.Seba.CarService.service;


import com.Seba.CarService.entity.Mechanic;
import com.Seba.CarService.repository.MechanicRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class MechanicUserDetailsService implements UserDetailsService {

    @Autowired
    private MechanicRepository mechanicRepository;

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException{
        Mechanic mechanic = mechanicRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("Mechanic negasit:" + username));

        return User.withUsername(mechanic.getUsername())
                .password(mechanic.getPassword())
                .roles("USER")
                .build();

    }
}
