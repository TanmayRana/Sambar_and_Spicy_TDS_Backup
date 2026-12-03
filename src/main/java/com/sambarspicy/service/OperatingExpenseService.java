package com.sambarspicy.service;

import com.sambarspicy.dto.ReportDtos.CreateExpenseRequest;
import com.sambarspicy.dto.ReportDtos.OperatingExpenseDto;
import com.sambarspicy.exception.ResourceNotFoundException;
import com.sambarspicy.model.OperatingExpense;
import com.sambarspicy.model.User;
import com.sambarspicy.repository.OperatingExpenseRepository;
import com.sambarspicy.repository.UserRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

@Service
public class OperatingExpenseService {

    private final OperatingExpenseRepository operatingExpenses;
    private final UserRepository users;
    private final SequenceSyncService sequenceSyncService;

    public OperatingExpenseService(OperatingExpenseRepository operatingExpenses,
                                  UserRepository users,
                                  SequenceSyncService sequenceSyncService) {
        this.operatingExpenses = operatingExpenses;
        this.users = users;
        this.sequenceSyncService = sequenceSyncService;
    }

    private User getActor(String username) {
        return users.findByUsername(username)
                .filter(User::getIsActive)
                .orElseThrow(() -> new ResourceNotFoundException("Active user not found"));
    }

    @Transactional(readOnly = true)
    public List<OperatingExpenseDto> getExpenses(LocalDate from, LocalDate to) {
        List<OperatingExpense> list;
        if (from != null && to != null) {
            list = operatingExpenses.findByBusinessDateBetweenOrderByBusinessDateDesc(from, to);
        } else if (from != null) {
            list = operatingExpenses.findByBusinessDateBetweenOrderByBusinessDateDesc(from, LocalDate.of(2099, 12, 31));
        } else if (to != null) {
            list = operatingExpenses.findByBusinessDateBetweenOrderByBusinessDateDesc(LocalDate.of(2000, 1, 1), to);
        } else {
            list = operatingExpenses.findAll(Sort.by(Sort.Direction.DESC, "businessDate", "id"));
        }

        return list.stream().map(this::toDto).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public OperatingExpenseDto createExpense(CreateExpenseRequest req, String username) {
        return sequenceSyncService.executeWithSequenceRecovery(
                List.of("operating_expenses"),
                () -> {
                    User actor = getActor(username);
                    OperatingExpense exp = new OperatingExpense(
                            req.businessDate(),
                            req.expenseCategory().trim(),
                            req.description().trim(),
                            req.amount().setScale(2, RoundingMode.HALF_UP),
                            actor
                    );
                    exp = operatingExpenses.saveAndFlush(exp);
                    return toDto(exp);
                }
        );
    }

    public OperatingExpenseDto toDto(OperatingExpense e) {
        return new OperatingExpenseDto(
                e.getId(),
                e.getBusinessDate(),
                e.getExpenseCategory(),
                e.getDescription(),
                e.getAmount(),
                e.getCreatedBy().getId(),
                e.getCreatedAt()
        );
    }
}
