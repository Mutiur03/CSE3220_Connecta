package com.connecta.backend.inbox.controller;

import com.connecta.backend.inbox.service.assignment.AssigneeScope;
import java.util.Locale;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

@Component
class AssigneeScopeConverter implements Converter<String, AssigneeScope> {
    @Override
    public AssigneeScope convert(String source) {
        return AssigneeScope.valueOf(source.strip().toUpperCase(Locale.ROOT));
    }
}
