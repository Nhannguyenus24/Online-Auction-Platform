package user.grpc;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.grpc.server.service.GrpcService;

import com.auction.grpc.GrpcErrorHandler;
import com.auction.proto.admin.user.*;

import reactor.core.publisher.Mono;
import user.service.AdminService;

/**
 * gRPC implementation of AdminUserService
 * Handles admin operations for user management and statistics
 */
@GrpcService
public class AdminGrpcService extends ReactorAdminUserServiceGrpc.AdminUserServiceImplBase {
    private static final Logger log = LoggerFactory.getLogger(AdminGrpcService.class);
    private final AdminService adminService;

    public AdminGrpcService(AdminService adminService) {
        this.adminService = adminService;
    }

    @Override
    public Mono<UserStatisticsResponse> getUserStatistics(Mono<UserStatisticsRequest> request) {
        return request.doOnNext(req -> log.debug("get user statistics request"))
                .flatMap(req ->
            adminService.getUserStatistics()
                .map(result -> result)
                .onErrorResume(e -> {
                    log.error("Get user statistics error: {}", e.getMessage());
                    return Mono.just(UserStatisticsResponse.newBuilder().build());
                })
        );
    }

    @Override
    public Mono<RegistrationStatisticsResponse> getRegistrationStatistics(Mono<RegistrationStatisticsRequest> request) {
        return request.doOnNext(req -> log.debug("get registration statistics request"))
                .flatMap(req ->
            adminService.getRegistrationStatistics(req)
                .map(result -> result)
                .onErrorResume(e -> {
                    log.error("Get registration statistics error: {}", e.getMessage());
                    return Mono.just(RegistrationStatisticsResponse.newBuilder().build());
                })
        );
    }

    @Override
    public Mono<GetUpgradeRequestsResponse> getUpgradeRequests(Mono<GetUpgradeRequestsRequest> request) {
        return request.doOnNext(req -> log.debug("get upgrade requests request"))
                .flatMap(req ->
            adminService.getUpgradeRequests(req)
                .map(result -> result)
                .doOnNext(result -> log.debug("Get upgrade requests successful"))
                .onErrorResume(e -> {
                    log.error("Get upgrade requests error: {}", e.getMessage());
                    return Mono.just(GetUpgradeRequestsResponse.newBuilder().build());
                })
        );
    }

    @Override
    public Mono<ApproveUpgradeRequestResponse> approveUpgradeRequest(Mono<ApproveUpgradeRequestRequest> request) {
        return request.doOnNext(req -> log.debug("approve upgrade request"))
                .flatMap(req ->
            adminService.approveUpgradeRequest(req)
                .map(result -> result)
                .doOnNext(result -> log.debug("Approve upgrade request successful"))
                .onErrorResume(e -> {
                    log.error("Approve upgrade request error: {}", e.getMessage());
                    return Mono.just(ApproveUpgradeRequestResponse.newBuilder()
                        .setSuccess(false)
                        .setMessage("Error: " + GrpcErrorHandler.publicMessage(e))
                        .build());
                })
        );
    }

    @Override
    public Mono<ProfitStatisticsResponse> getProfitStatistics(Mono<ProfitStatisticsRequest> request) {
        return request.doOnNext(req -> log.debug("get profit statistics request"))
                .flatMap(req ->
            adminService.getProfitStatistics(req)
                .map(result -> result)
                .doOnNext(result -> log.debug("Profit statistics successful"))
                .onErrorResume(e -> {
                    log.error("Get profit statistics error: {}", e.getMessage());
                    return Mono.just(ProfitStatisticsResponse.newBuilder().build());
                })
        );
    }

    @Override
    public Mono<GetAllUsersResponse> getAllUsers(Mono<GetAllUsersRequest> request) {
        return request.doOnNext(req -> log.debug("get all users request"))
                .flatMap(req ->
            adminService.getAllUsers(req)
                .map(result -> result)
                .doOnNext(result -> log.info("Get all users successful - count: {}", result.getUsersCount()))
                .onErrorResume(e -> {
                    log.error("Get all users error: {}", e.getMessage());
                    return Mono.just(GetAllUsersResponse.newBuilder().build());
                })
        );
    }
}
