package gateway.grpc;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import com.auction.proto.admin.user.*;

import io.grpc.ManagedChannel;
import reactor.core.publisher.Mono;

@Component
public class AdminUserGrpcClient {
    private static final Logger log = LoggerFactory.getLogger(AdminUserGrpcClient.class);
    
    private final ReactorAdminUserServiceGrpc.ReactorAdminUserServiceStub adminUserServiceStub;

    public AdminUserGrpcClient(@Qualifier("userChannel") ManagedChannel channel) {
        adminUserServiceStub = ReactorAdminUserServiceGrpc.newReactorStub(channel);
    }

    public Mono<UserStatisticsResponse> getUserStatistics(UserStatisticsRequest request) {
        log.debug("gRPC getUserStatistics request");
        return adminUserServiceStub.getUserStatistics(Mono.just(request));
    }

    public Mono<RegistrationStatisticsResponse> getRegistrationStatistics(RegistrationStatisticsRequest request) {
        log.debug("gRPC getRegistrationStatistics request");
        return adminUserServiceStub.getRegistrationStatistics(Mono.just(request));
    }

    public Mono<GetUpgradeRequestsResponse> getUpgradeRequests(GetUpgradeRequestsRequest request) {
        log.debug("gRPC getUpgradeRequests request");
        return adminUserServiceStub.getUpgradeRequests(Mono.just(request));
    }

    public Mono<ApproveUpgradeRequestResponse> approveUpgradeRequest(ApproveUpgradeRequestRequest request) {
        log.debug("gRPC approveUpgradeRequest request");
        return adminUserServiceStub.approveUpgradeRequest(Mono.just(request));
    }

    public Mono<ProfitStatisticsResponse> getProfitStatistics(ProfitStatisticsRequest request) {
        log.debug("gRPC getProfitStatistics request");
        return adminUserServiceStub.getProfitStatistics(Mono.just(request));
    }

    public Mono<GetAllUsersResponse> getAllUsers(GetAllUsersRequest request) {
        log.debug("gRPC getAllUsers request");
        return adminUserServiceStub.getAllUsers(Mono.just(request));
    }
}
