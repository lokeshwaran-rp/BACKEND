package com.example.taskmanagement.repository;

import com.example.taskmanagement.enums.Role;
import com.example.taskmanagement.model.User;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends MongoRepository<User, String> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    List<User> findByRoleOrderByNameAsc(Role role);
}
