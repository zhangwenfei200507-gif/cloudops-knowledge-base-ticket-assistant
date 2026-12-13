package com.zwf.aisupport.controller;

import com.zwf.aisupport.common.result.Result;
import com.zwf.aisupport.dto.TicketAssignDTO;
import com.zwf.aisupport.dto.TicketCreateDTO;
import com.zwf.aisupport.dto.TicketStatusUpdateDTO;
import com.zwf.aisupport.service.TicketService;
import com.zwf.aisupport.vo.PageVO;
import com.zwf.aisupport.vo.TicketVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/tickets")
public class TicketController {
    private final TicketService ticketService;

    public TicketController(TicketService ticketService) {
        this.ticketService = ticketService;
    }

    @PostMapping
    public Result<Void> create(@Valid @RequestBody TicketCreateDTO ticketCreateDTO) {
        ticketService.create(ticketCreateDTO);
        return Result.success();
    }

    @GetMapping
    public Result<PageVO<TicketVO>> listAllTickets(@RequestParam(required = false) String keyword,
                                                   @RequestParam(required = false) String status,
                                                   @RequestParam(required = false) String priority,
                                                   @RequestParam(required = false) Integer page,
                                                   @RequestParam(required = false) Integer size) {
        return Result.success(ticketService.listAllTickets(keyword, status, priority, page, size));
    }

    @GetMapping("/{id}")
    public Result<TicketVO> getDetail(@PathVariable Long id) {
        return Result.success(ticketService.getDetail(id));
    }

    @PatchMapping("/{id}/status")
    public Result<Void> updateStatus(@PathVariable Long id,
                                     @Valid @RequestBody TicketStatusUpdateDTO ticketStatusUpdateDTO) {
        ticketService.updateStatus(id, ticketStatusUpdateDTO);
        return Result.success();
    }

    @PatchMapping("/{id}/resolve")
    public Result<Void> resolveTicket(@PathVariable Long id) {
        ticketService.resolveTicket(id);
        return Result.success();
    }

    @PatchMapping("/{id}/assign")
    public Result<Void> assignTicket(@PathVariable Long id,
                                     @Valid @RequestBody TicketAssignDTO ticketAssignDTO) {
        ticketService.assignTicket(id, ticketAssignDTO);
        return Result.success();
    }

    @PatchMapping("/{id}/close")
    public Result<Void> closeTicket(@PathVariable Long id) {
        ticketService.closeTicket(id);
        return Result.success();
    }
}
