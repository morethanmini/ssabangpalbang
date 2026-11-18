package com.ssafy.ssabangpalbang.bmphoto.service;

import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.*;
import com.ssafy.ssabangpalbang.bmphoto.integration.BmPhotoTargetAdapter;
import com.ssafy.ssabangpalbang.bmphoto.repository.BmPhotoRepository;
import com.ssafy.ssabangpalbang.global.error.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Clock;
import java.util.List;
import java.util.function.Function;

@Component
public class BmPhotoTransactions {
    private final TransactionTemplate transaction;
    private final AdminBmAccessService access;
    private final List<BmPhotoTargetAdapter> targets;
    private final BmPhotoRepository repository;
    private final Clock clock;
    public record Context(long actor,TargetRef target,TargetStamp stamp,BmPhotoRepository.CollectionRow collection,BmPhotoTargetAdapter adapter) {}
    @Autowired public BmPhotoTransactions(PlatformTransactionManager manager,AdminBmAccessService access,List<BmPhotoTargetAdapter> targets,BmPhotoRepository repository,Clock clock){this(new TransactionTemplate(manager),access,targets,repository,clock);}
    public BmPhotoTransactions(TransactionTemplate template,AdminBmAccessService access,List<BmPhotoTargetAdapter> targets,BmPhotoRepository repository,Clock clock){
        this.transaction=template;template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.access=access;this.targets=List.copyOf(targets);this.repository=repository;this.clock=clock;
    }
    public <T>T with(TargetRef target,Long version,boolean editable,boolean create,Function<Context,T> action){
        if(target==null||target.type()==null||target.id()<1)BmPhotoPolicy.invalid();
        return transaction.execute(status->{long actor=access.requireActiveBmAdmin();
            var adapter=targets.stream().filter(t->t.supports(target.type())).findFirst().orElseThrow(()->new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE));
            var stamp=adapter.lock(target,version,editable);var collection=repository.collection(target,create,clock.instant());
            return action.apply(new Context(actor,target,stamp,collection,adapter));});
    }
    /** Internal resource bookkeeping only; never used to grant user access or to apply a manifest. */
    public <T>T system(Function<BmPhotoRepository,T> action){return transaction.execute(status->action.apply(repository));}
}
