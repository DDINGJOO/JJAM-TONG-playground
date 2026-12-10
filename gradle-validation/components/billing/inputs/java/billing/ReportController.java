package billing;
import org.springframework.web.bind.annotation.*;
@RestController public class ReportController {
    @GetMapping("/billing/closing")
    public String report() { return format(); }
    private String format() { return "ready"; }
}
