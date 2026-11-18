package com.ssafy.ssabangpalbang.admin.integration;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;

@Tag("postgres") @Testcontainers
@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={
        "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true"})
class BmAdminAuthorizationPostgresTest extends BmAdminIntegrationTestSupport {
    @Container static final PostgreSQLContainer<?> POSTGRES=Be033PostgresContainerFactory.create();
    @Autowired AdminBmAccessService access;
    @Autowired PlatformTransactionManager transactions;
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",POSTGRES::getJdbcUrl);p.add("spring.datasource.username",POSTGRES::getUsername);
        p.add("spring.datasource.password",POSTGRES::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    @AfterEach void clearIdentity() {SecurityContextHolder.clearContext();}

    @Test void requiresExistingTransaction() {
        authenticate(newAccount(AdminPermission.BM).getId());
        assertThatThrownBy(access::requireActiveBmAdmin).isInstanceOf(IllegalTransactionStateException.class);
    }

    @ParameterizedTest @ValueSource(booleans={true,false})
    void cachedAuthenticationAndJpaStateCannotHideRevocation(boolean grant) {
        long id=newAccount(AdminPermission.BM).getId();authenticate(id);
        var outside=outside();
        assertThatThrownBy(()->new TransactionTemplate(transactions).execute(s->{
            var stale=accounts.findById(id).orElseThrow();
            assertThat(stale.isActive()).isTrue();assertThat(stale.getPermissions()).contains(AdminPermission.BM);
            outside.update(revokeSql(grant),id);
            assertThat(stale.isActive()).isTrue(); // intentionally stale persistence context
            return access.requireActiveBmAdmin();
        })).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ADMIN_ACCESS_DENIED));
    }

    @ParameterizedTest @ValueSource(booleans={true,false})
    void authorizedTransactionProtectsAccountAndGrantUntilCommit(boolean grant) throws Exception {
        long id=newAccount(AdminPermission.BM).getId();
        var locked=new CountDownLatch(1);var release=new CountDownLatch(1);
        var executor=Executors.newSingleThreadExecutor();
        var transaction=executor.submit(()->{
            authenticate(id);
            try {return new TransactionTemplate(transactions).execute(s->{
                assertThat(access.requireActiveBmAdmin()).isEqualTo(id);locked.countDown();
                try {assertThat(release.await(15,TimeUnit.SECONDS)).isTrue();}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
                return id;
            });}finally {SecurityContextHolder.clearContext();}
        });
        try {
            assertThat(locked.await(15,TimeUnit.SECONDS)).isTrue();
            try(var connection=POSTGRES.createConnection("")) {
                connection.setAutoCommit(false);
                try(var statement=connection.createStatement()) {statement.execute("SET LOCAL lock_timeout='300ms'");}
                try(var statement=connection.prepareStatement(revokeSql(grant))) {
                    statement.setLong(1,id);
                    assertThatThrownBy(statement::executeUpdate).isInstanceOfSatisfying(SQLException.class,
                            e->assertThat(e.getSQLState()).isEqualTo("55P03"));
                }finally {connection.rollback();}
            }
        }finally {release.countDown();executor.shutdown();}
        assertThat(transaction.get(15,TimeUnit.SECONDS)).isEqualTo(id);
        assertThat(outside().update(revokeSql(grant),id)).isEqualTo(1);
        authenticate(id);
        assertThatThrownBy(()->new TransactionTemplate(transactions).execute(s->access.requireActiveBmAdmin()))
                .isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ADMIN_ACCESS_DENIED));
    }

    private JdbcTemplate outside() {
        return new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword()));
    }
    private String revokeSql(boolean grant) {
        return grant?"DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'":"UPDATE admin_account SET status='DISABLED' WHERE id=?";
    }
    private void authenticate(long id) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AdminPrincipal(id,"test","가상 관리자",Set.of(AdminPermission.BM)),null,List.of()));
    }
}
