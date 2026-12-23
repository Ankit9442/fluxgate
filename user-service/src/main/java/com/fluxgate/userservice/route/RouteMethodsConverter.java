package com.fluxgate.userservice.route;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
class RouteMethodsConverter implements AttributeConverter<Set<RouteMethod>, String> {

    @Override
    public String convertToDatabaseColumn(Set<RouteMethod> methods) {
        return methods.stream().sorted().map(Enum::name).collect(Collectors.joining(","));
    }

    @Override
    public Set<RouteMethod> convertToEntityAttribute(String column) {
        return Arrays.stream(column.split(","))
                .map(RouteMethod::valueOf)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(RouteMethod.class)));
    }
}
