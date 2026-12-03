package vn.rikkei.jobmatch.application;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.jobmatch.common.BadRequestException;
import vn.rikkei.jobmatch.common.BusinessException;
import vn.rikkei.jobmatch.common.ResourceNotFoundException;
import vn.rikkei.jobmatch.job.Job;
import vn.rikkei.jobmatch.job.JobRepository;

@Service
@Transactional
public class ApplicationService {

    private static final Set<String> VALID_STATUSES = Set.of("SUBMITTED", "REVIEWING", "REJECTED", "HIRED");
    private static final Map<String, Set<String>> ALLOWED_TRANSITIONS = Map.of(
            "SUBMITTED", Set.of("REVIEWING", "REJECTED"),
            "REVIEWING", Set.of("REJECTED", "HIRED")
    );

    private final ApplicationRepository applicationRepository;
    private final JobRepository jobRepository;

    public ApplicationService(ApplicationRepository applicationRepository, JobRepository jobRepository) {
        this.applicationRepository = applicationRepository;
        this.jobRepository = jobRepository;
    }

    public ApplicationResponse apply(Long jobId, ApplyRequest req) {
        Job job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tin tuyển dụng id=" + jobId));
        if (!"OPEN".equals(job.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "JOB_CLOSED", "Tin tuyển dụng đã đóng");
        }
        String email = req.candidateEmail().trim().toLowerCase();
        if (applicationRepository.existsByJobIdAndCandidateEmailIgnoreCase(jobId, email)) {
            throw new BusinessException(HttpStatus.CONFLICT, "ALREADY_APPLIED", "Ứng viên đã nộp hồ sơ cho tin này");
        }
        JobApplication a = new JobApplication();
        a.setJob(job);
        a.setCandidateEmail(email);
        a.setStatus("SUBMITTED");
        a.setAppliedAt(LocalDateTime.now().withNano(0));
        return ApplicationResponse.from(applicationRepository.save(a));
    }

    public ApplicationResponse updateStatus(Long id, UpdateApplicationStatusRequest req) {
        JobApplication application = applicationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy hồ sơ id=" + id));
        String newStatus = req.status();
        Set<String> allowed = ALLOWED_TRANSITIONS.getOrDefault(application.getStatus(), Set.of());
        if (!allowed.contains(newStatus)) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVALID_TRANSITION",
                    "Không thể chuyển trạng thái từ " + application.getStatus() + " sang " + newStatus);
        }
        application.setStatus(newStatus);
        if ("HIRED".equals(newStatus)) {
            application.getJob().setStatus("CLOSED");
        }
        return ApplicationResponse.from(applicationRepository.save(application));
    }

    @Transactional(readOnly = true)
    public List<ApplicationResponse> getByJob(Long jobId, String status) {
        if (!jobRepository.existsById(jobId)) {
            throw new ResourceNotFoundException("Không tìm thấy tin tuyển dụng id=" + jobId);
        }
        List<JobApplication> apps;
        if (status == null || status.isBlank()) {
            apps = applicationRepository.findByJobIdOrderByAppliedAtAscIdAsc(jobId);
        } else {
            String normalized = status.trim().toUpperCase();
            if (!VALID_STATUSES.contains(normalized)) {
                throw new BadRequestException("Trạng thái hồ sơ không hợp lệ: " + status);
            }
            apps = applicationRepository.findByJobIdAndStatusOrderByAppliedAtAscIdAsc(jobId, normalized);
        }
        return apps.stream().map(ApplicationResponse::from).toList();
    }
}
