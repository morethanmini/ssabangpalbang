package com.ssafy.ssabangpalbang.quality;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;

@Tag("postgres")
@Testcontainers
class Be033ErdV7ConstraintPostgresTest {

    private static final Set<String> EXPECTED_FOREIGN_KEYS = Set.of(
            "member_preference(member_id)->member(id)",
            "social_account(member_id)->member(id)",
            "fcm_token(member_id)->member(id)",
            "follow(follower_id)->member(id)",
            "follow(following_id)->member(id)",
            "notification(recipient_id)->member(id)",
            "notification(actor_id)->member(id)",
            "apartment_transaction(apartment_id)->apartment(id)",
            "apartment_favorite(member_id)->member(id)",
            "apartment_favorite(apartment_id)->apartment(id)",
            "study(apartment_id)->apartment(id)",
            "study(leader_id)->member(id)",
            "study_notice(study_id)->study(id)",
            "study_application(study_id)->study(id)",
            "study_application(applicant_id)->member(id)",
            "study_member(study_id)->study(id)",
            "study_member(member_id)->member(id)",
            "schedule(study_id)->study(id)",
            "file_meta(owner_id)->member(id)",
            "file_meta(study_id)->study(id)",
            "chat_message(study_id)->study(id)",
            "chat_message(sender_id)->member(id)",
            "chat_message(image_file_id)->file_meta(id)",
            "chat_read_status(study_id)->study(id)",
            "chat_read_status(member_id)->member(id)",
            "field_session(study_id)->study(id)",
            "field_session(ended_by_id)->member(id)",
            "field_participant(session_id)->field_session(id)",
            "field_participant(member_id)->member(id)",
            "checklist(session_id)->field_session(id)",
            "checklist(member_id)->member(id)",
            "checklist_item(checklist_id)->checklist(id)",
            "field_record(session_id)->field_session(id)",
            "field_record(checklist_item_id)->checklist_item(id)",
            "field_record(author_id)->member(id)",
            "field_record(photo_file_id)->file_meta(id)",
            "field_record(source_record_id)->field_record(id)",
            "checklist_answer(checklist_item_id)->checklist_item(id)",
            "report(study_id)->study(id)",
            "report(apartment_id)->apartment(id)",
            "report(field_session_id)->field_session(id)",
            "report_evidence(report_id)->report(id)",
            "report_evidence(field_record_id)->field_record(id)",
            "report_favorite(member_id)->member(id)",
            "report_favorite(report_id)->report(id)",
            "post(author_id)->member(id)",
            "post(report_id)->report(id)",
            "post(apartment_id)->apartment(id)",
            "post_comment(post_id)->post(id)",
            "post_comment(author_id)->member(id)",
            "post_like(post_id)->post(id)",
            "post_like(member_id)->member(id)",
            "post_attachment(post_id)->post(id)",
            "post_attachment(file_id)->file_meta(id)",
            "chatbot_conversation(member_id)->member(id)",
            "chatbot_conversation(apartment_id)->apartment(id)",
            "chatbot_message(conversation_id)->chatbot_conversation(id)",
            "apartment_rag_document(apartment_id)->apartment(id)",
            "stt_job(member_id)->member(id)",
            "stt_job(study_id)->study(id)",
            "stt_job(session_id)->field_session(id)",
            "stt_job(audio_file_id)->file_meta(id)",
            "stt_job(checklist_item_id)->checklist_item(id)",
            "stt_job(field_record_id)->field_record(id)",
            "stt_job_attempt(stt_job_id)->stt_job(id)",
            "stt_job_attempt(member_id)->member(id)",
            "field_visit_start_request(member_id)->member(id)",
            "field_visit_start_request(study_id)->study(id)",
            "field_visit_start_request(session_id)->field_session(id)",
            "field_visit_start_request(participant_id)->field_participant(id)",
            "field_visit_candidate(session_id)->field_session(id)",
            "field_visit_candidate(member_id)->member(id)",
            "stt_dispatch_outbox(stt_job_id)->stt_job(id)",
            "stt_dispatch_outbox(audio_file_id)->file_meta(id)",
            "stt_audio_cleanup_job(audio_file_id)->file_meta(id)",
            "field_visit_route(session_id)->field_session(id)",
            "field_visit_route(generated_by_id)->member(id)",
            "field_visit_route_waypoint(route_id)->field_visit_route(id)",
            "field_visit_route_waypoint_item(waypoint_id)->field_visit_route_waypoint(id)",
            "field_visit_route_waypoint_item(checklist_item_id)->checklist_item(id)",
            "apartment_image(apartment_id)->apartment(id)",
            "field_visit_close_vote(field_session_id)->field_session(id)",
            "field_visit_close_vote(field_participant_id)->field_participant(id)",
            "member_review(study_id)->study(id)",
            "member_review(reviewer_id)->member(id)",
            "member_review(reviewee_id)->member(id)",
            "member_review_tag(review_id)->member_review(id)",
            "checklist_generation_progress(session_id)->field_session(id)",
            "checklist_generation_progress(member_id)->member(id)",
            "apartment_match_rule(apartment_id)->apartment(id)",
            "apartment_kapt_link_decision(apartment_id)->apartment(id)",
            "apartment_kapt_alias(apartment_id)->apartment(id)",
            "ingest_gap(exclusion_rule_id)->ingest_exclusion_rule(id)",
            "transaction_relink_item(history_id)->transaction_relink_history(id)",
            "batch_job_execution(job_instance_id)->batch_job_instance(job_instance_id)",
            "batch_job_execution_params(job_execution_id)->batch_job_execution(job_execution_id)",
            "batch_step_execution(job_execution_id)->batch_job_execution(job_execution_id)",
            "batch_step_execution_context(step_execution_id)->batch_step_execution(step_execution_id)",
            "batch_job_execution_context(job_execution_id)->batch_job_execution(job_execution_id)",
            "member_withdrawal(member_id)->member(id)",
            // V43 file_derivative(29), V47 ai_execution(208)
            "file_derivative(source_file_id)->file_meta(id)",
            "file_derivative(derivative_file_id)->file_meta(id)",
            "ai_execution_attempt(run_id)->ai_execution_run(id)",
            "ai_execution_event(run_id)->ai_execution_run(id)",
            // BE-073 apartment_review_pending(215)
            "apartment_review_pending(member_id)->member(id)",
            "apartment_review_pending(field_session_id)->field_session(id)",
            // V78 apartment_review(214)
            "apartment_review(apartment_id)->apartment(id)",
            "apartment_review(member_id)->member(id)",
            // V45 photo_job(54), V46 file_derivative 임대(30)
            "photo_job(field_record_id)->field_record(id)",
            "photo_job(member_id)->member(id)",
            "photo_job(study_id)->study(id)",
            "photo_job(photo_file_id)->file_meta(id)",
            "photo_job_outbox(photo_job_id)->photo_job(id)",
            "photo_job_outbox(photo_file_id)->file_meta(id)",
            "file_derivative(upload_file_id)->file_meta(id)",
            // V48 admin_account(211)
            "admin_account_permission(admin_account_id)->admin_account(id)",
            "admin_audit_log(admin_account_id)->admin_account(id)",
            // V57 content_report(102)
            "content_report(reporter_id)->member(id)",
            "content_report(target_owner_id)->member(id)",
            // V59 member_block(106)
            "member_block(blocker_id)->member(id)",
            "member_block(blocked_id)->member(id)",
            // Existing BM/STT additions V49-58 and BE-050 V60. Keep this global manifest exact.
            "admin_member(member_id)->member(id)",
            "business_account(created_by_member_id)->member(id)",
            "business_account(updated_by_member_id)->member(id)",
            "business_account(deleted_by_member_id)->member(id)",
            "business_account(created_by_admin_id)->admin_account(id)",
            "business_account(updated_by_admin_id)->admin_account(id)",
            "business_account(deleted_by_admin_id)->admin_account(id)",
            "business_application(business_id)->business_account(id)",
            "business_audit_log(business_id)->business_account(id)",
            "business_audit_log(application_id)->business_application(id)",
            "business_audit_log(actor_member_id)->member(id)",
            "business_audit_log(actor_admin_id)->admin_account(id)",
            "field_record_transcript_segment(field_record_id)->field_record(id)",
            "presale_campaign(business_id)->business_account(id)",
            "presale_campaign(created_by_member_id)->member(id)",
            "presale_campaign(updated_by_member_id)->member(id)",
            "presale_campaign(deleted_by_member_id)->member(id)",
            "presale_campaign(created_by_admin_id)->admin_account(id)",
            "presale_campaign(updated_by_admin_id)->admin_account(id)",
            "presale_campaign(deleted_by_admin_id)->admin_account(id)",
            "presale_campaign_revision(campaign_id)->presale_campaign(id)",
            "presale_campaign_revision(created_by_member_id)->member(id)",
            "presale_campaign_revision(created_by_admin_id)->admin_account(id)",
            "presale_campaign_audit(campaign_id)->presale_campaign(id)",
            "presale_campaign_audit(campaign_id,revision)->presale_campaign_revision(campaign_id,revision)",
            "presale_campaign_audit(actor_member_id)->member(id)",
            "presale_campaign_audit(actor_admin_id)->admin_account(id)",
            "broker_office(business_id)->business_account(id)",
            "broker_office(created_by_admin_id)->admin_account(id)",
            "broker_office(updated_by_admin_id)->admin_account(id)",
            "broker_office(deleted_by_admin_id)->admin_account(id)",
            "broker_office_audit(office_id)->broker_office(id)",
            "broker_office_audit(actor_admin_id)->admin_account(id)",
            "partner_profile(business_id)->business_account(id)",
            "partner_profile(created_by_admin_id)->admin_account(id)",
            "partner_profile(updated_by_admin_id)->admin_account(id)",
            "partner_profile(deleted_by_admin_id)->admin_account(id)",
            "partner_profile_region(partner_id)->partner_profile(id)",
            "partner_profile_audit(partner_id)->partner_profile(id)",
            "partner_profile_audit(actor_admin_id)->admin_account(id)",
            "property_listing(office_id)->broker_office(id)",
            "property_listing(apartment_id)->apartment(id)",
            "property_listing(created_by_admin_id)->admin_account(id)",
            "property_listing(updated_by_admin_id)->admin_account(id)",
            "property_listing(deleted_by_admin_id)->admin_account(id)",
            "property_listing_audit(listing_id)->property_listing(id)",
            "property_listing_audit(actor_admin_id)->admin_account(id)",
            // V76-77 administrator-owned immutable BM photos.
            "bm_photo_collection(campaign_id)->presale_campaign(id)",
            "bm_photo_collection(partner_id)->partner_profile(id)",
            "bm_photo_collection(listing_id)->property_listing(id)",
            "bm_photo_collection(id,current_revision)->bm_photo_revision(collection_id,revision)",
            "bm_photo_asset(collection_id)->bm_photo_collection(id)",
            "bm_photo_asset(uploader_admin_id)->admin_account(id)",
            "bm_photo_revision(collection_id)->bm_photo_collection(id)",
            "bm_photo_revision(actor_admin_id)->admin_account(id)",
            "bm_photo_revision(representative_asset_id,collection_id)->bm_photo_asset(id,collection_id)",
            "bm_photo_revision_item(collection_id,revision)->bm_photo_revision(collection_id,revision)",
            "bm_photo_revision_item(asset_id,collection_id)->bm_photo_asset(id,collection_id)",
            "bm_photo_operation(collection_id)->bm_photo_collection(id)",
            "bm_photo_operation(actor_admin_id)->admin_account(id)",
            "bm_photo_operation(asset_id,collection_id)->bm_photo_asset(id,collection_id)",
            "bm_photo_cleanup_intent(asset_id)->bm_photo_asset(id)",
            // V79 report_publication(34)
            "report_publication(report_id)->report(id)",
            "report_publication(published_by)->member(id)",
            "report_publication_consent(report_id)->report(id)",
            "report_publication_consent(member_id)->member(id)",
            "report_publication_photo_approval(field_record_id)->field_record(id)",
            "report_publication_photo_approval(derivative_id)->file_derivative(id)",
            // V80 report_publication 철회(36)
            "report_publication(withdrawn_by)->member(id)",
            // V86 ugc_rules_agreement(115)
            "ugc_rules_agreement(member_id)->member(id)",
            // V88 residence_evidence(221). access_log.evidence_file_id는 FK 없음(거부 기록은 없는 ID일 수 있다)
            "residence_evidence_file(member_id)->member(id)",
            "residence_evidence_access_log(admin_account_id)->admin_account(id)",
            // V102 apartment_visit_certification_override(215). apartment_id는 FK 없음(병합 이전 대상)
            "apartment_visit_certification_override(member_id)->member(id)",
            "apartment_visit_certification_override(admin_account_id)->admin_account(id)",
            "apartment_visit_certification_access_log(admin_account_id)->admin_account(id)",
            // V103 location ledger(127). study_id·field_session_id·consent_event_id는 FK 없음(원장 독립 보존)
            "location_consent_event(member_id)->member(id)",
            "location_usage_ledger(member_id)->member(id)",
            "location_ledger_view_audit(admin_account_id)->admin_account(id)",
            // V106 identity verification(217). Audit intentionally outlives request/member erasure.
            "identity_verification_request(member_id)->member(id)",
            "identity_verification_access(admin_id)->admin_account(id)",
            // Existing V83/V89 and V93-V97 definitions also belong in the exact schema manifest.
            "field_photo_draft(session_id)->field_session(id)",
            "field_photo_draft(member_id)->member(id)",
            "field_photo_draft(photo_file_id)->file_meta(id)",
            "field_photo_draft_suggestion(draft_id)->field_photo_draft(id)",
            "field_photo_draft_suggestion(checklist_item_id)->checklist_item(id)",
            "field_record(source_photo_draft_id)->field_photo_draft(id)",
            "photo_job(draft_id)->field_photo_draft(id)",
            "field_photo_draft_observation(draft_id)->field_photo_draft(id)",
            "service_metric_consent(member_id)->member(id)",
            "service_metric_event(member_id)->member(id)",
            "service_metric_event(business_id)->business_account(id)",
            "bm_inquiry(member_id)->member(id)",
            "bm_inquiry(recipient_business_id)->business_account(id)",
            "bm_inquiry_action(inquiry_id)->bm_inquiry(id)",
            "bm_inquiry_action(actor_member_id)->member(id)",
            "bm_inquiry_action(actor_admin_id)->admin_account(id)",
            "business_metric_viewer(business_id)->business_account(id)",
            "business_metric_viewer(member_id)->member(id)",
            "business_metric_viewer(granted_by_admin_id)->admin_account(id)",
            "business_metric_grant_audit(business_id)->business_account(id)",
            "business_metric_grant_audit(member_id)->member(id)",
            "business_metric_grant_audit(actor_admin_id)->admin_account(id)",
            "business_performance_event(member_id)->member(id)",
            "business_performance_event(business_id)->business_account(id)",
            "business_performance_event(impression_id)->business_performance_event(id)",
            "bm_billing_contract(business_id)->business_account(id)",
            "bm_billing_contract(created_by_admin_id)->admin_account(id)",
            "bm_billing_invoice(business_id,contract_id)->bm_billing_contract(business_id,id)",
            "bm_billing_invoice(created_by_admin_id)->admin_account(id)",
            "bm_billing_source(invoice_id)->bm_billing_invoice(id)",
            "bm_billing_adjustment(invoice_id)->bm_billing_invoice(id)",
            "bm_billing_adjustment(created_by_admin_id)->admin_account(id)",
            "bm_billing_payment(invoice_id)->bm_billing_invoice(id)",
            "bm_billing_payment(reversal_of)->bm_billing_payment(id)",
            "bm_billing_payment(created_by_admin_id)->admin_account(id)",
            "bm_billing_operation(business_id)->business_account(id)",
            "bm_billing_operation(actor_admin_id)->admin_account(id)",
            // V105 moderation_decision·member_sanction(105)
            "moderation_decision(admin_account_id)->admin_account(id)",
            "member_sanction(member_id)->member(id)",
            "member_sanction(decision_id)->moderation_decision(id)",
            "member_sanction(admin_account_id)->admin_account(id)",
            "member_sanction(released_by_admin_id)->admin_account(id)",
            "content_report(decision_id)->moderation_decision(id)",
            // V109 residence_application(218). identity_request_id는 FK 없음(본인확인 행은 백업에서 빠진다)
            "residence_application(member_id)->member(id)",
            "residence_application(apartment_id)->apartment(id)",
            "residence_application(reviewer_admin_id)->admin_account(id)",
            "residence_application_evidence(evidence_file_id)->residence_evidence_file(id)",
            "residence_application_evidence(application_id)->residence_application(id)",
            "residence_application_event(application_id)->residence_application(id)",
            "residence_application_event(admin_id)->admin_account(id)",
            // V112 report_publication_text_override(32 BE-010)
            "report_publication_text_override(report_id)->report(id)",
            "report_publication_text_override(updated_by)->member(id)",
            // V114 report_rating(243 MENTOR-02)
            "report_rating(report_id)->report(id)",
            "report_rating(member_id)->member(id)",
            // V116 post.study_id(249 MENTOR-06)
            "post(study_id)->study(id)",
            // V115 tts_job(291 AI-019)
            "tts_job(upload_file_id)->file_meta(id)",
            "tts_job(audio_file_id)->file_meta(id)",
            "tts_job(owner_id)->member(id)"
    );

    private static final Set<String> EXPECTED_CASCADE_FOREIGN_KEYS = Set.of(
            "field_visit_route_waypoint(route_id)->field_visit_route(id)",
            "field_visit_route_waypoint_item(waypoint_id)->field_visit_route_waypoint(id)",
            "field_visit_route_waypoint_item(checklist_item_id)->checklist_item(id)",
            "member_review_tag(review_id)->member_review(id)",
            "admin_account_permission(admin_account_id)->admin_account(id)",
            "field_record_transcript_segment(field_record_id)->field_record(id)",
            "apartment_review_pending(member_id)->member(id)",
            "apartment_review_pending(field_session_id)->field_session(id)",
            "apartment_review(member_id)->member(id)",
            "apartment_visit_certification_override(member_id)->member(id)",
            "bm_inquiry_action(inquiry_id)->bm_inquiry(id)",
            "business_performance_event(impression_id)->business_performance_event(id)",
            "residence_application_evidence(application_id)->residence_application(id)",
            "residence_application_event(application_id)->residence_application(id)"
    );

    private static final Set<String> EXPECTED_UNIQUES = Set.of(
            "member(email)", "member(nickname)",
            "member_preference(member_id)",
            "social_account(provider,social_user_id)",
            "fcm_token(token)", "fcm_token(member_id,device_id)",
            "follow(follower_id,following_id)",
            "notification(idempotency_key)",
            "apartment(complex_code)",
            "apartment_transaction(dedup_key)",
            "apartment_favorite(member_id,apartment_id)",
            "study_application(study_id,applicant_id)",
            "study_member(study_id,member_id)",
            "schedule(study_id)",
            "file_meta(s3_key)",
            "chat_read_status(study_id,member_id)",
            "field_session(study_id)",
            "field_participant(session_id,member_id)",
            "checklist(session_id,member_id)",
            "checklist_item(checklist_id,display_order)",
            "field_record(client_request_id)",
            "checklist_answer(checklist_item_id)",
            "report(study_id)",
            "report(field_session_id)",
            "report_evidence(report_id,field_record_id,claim_key)",
            "report_favorite(member_id,report_id)",
            "post_like(post_id,member_id)",
            "post_attachment(post_id,file_id)",
            "post_attachment(post_id,display_order)",
            "apartment_rag_document(reindex_key)",
            "stt_job(stt_id)",
            "stt_job(audio_file_id)",
            "stt_job(member_id,initial_client_request_id)",
            "stt_job(field_record_id)",
            "stt_job_attempt(member_id,client_request_id)",
            "stt_job_attempt(stt_job_id,attempt_no)",
            "field_visit_start_request(member_id,client_request_id)",
            "field_visit_candidate(session_id,member_id)",
            "stt_dispatch_outbox(stt_id,attempt_no)",
            "stt_audio_cleanup_job(audio_file_id)",
            "field_visit_route(session_id)",
            "field_visit_route_waypoint(route_id,sequence)",
            "field_visit_route_waypoint_item(waypoint_id,checklist_item_id)",
            "apartment_image(object_key)",
            "field_visit_close_vote(field_session_id,field_participant_id)",
            "member_review(study_id,reviewer_id,reviewee_id)",
            "member_review_tag(review_id,tag_code)",
            "checklist_generation_progress(session_id,member_id,attempt_id)",
            "apartment_ingest_task(run_key,lawd_code)",
            "transaction_ingest_task(run_key,lawd_code,deal_ym)",
            "transaction_source_record(content_hash)",
            "transaction_link_review(apt_seq,apt_dong,apartment_id)",
            "batch_job_instance(job_name,job_key)",
            "file_derivative(source_file_id,derivative_kind,version)",
            "file_derivative(derivative_file_id)",
            "ai_execution_run(run_key)",
            "ai_execution_attempt(run_id,attempt_no)",
            "ai_execution_event(dedup_key)",
            "apartment_review_pending(field_session_id,member_id)",
            "photo_job(job_id)",
            "photo_job(field_record_id,stage)",
            "photo_job_outbox(job_id,attempt_no)",
            // V48 admin_account(211)
            "admin_account(login_id)",
            // V57 content_report(102·103)
            "content_report(reporter_id,target_type,target_id,target_part)",
            // V59 member_block(106)
            "member_block(blocker_id,blocked_id)",
            "business_account(created_by_member_id,client_request_id)",
            "business_account(created_by_admin_id,client_request_id)",
            "business_application(business_id,version)",
            "field_record_transcript_segment(field_record_id,seq)",
            "presale_campaign(created_by_member_id,client_request_id)",
            "presale_campaign(created_by_admin_id,client_request_id)",
            "presale_campaign_revision(campaign_id,revision)",
            "broker_office(business_id)",
            "broker_office(created_by_admin_id,client_request_id)",
            "broker_office_audit(office_id,office_version)",
            "partner_profile(business_id)",
            "partner_profile(created_by_admin_id,client_request_id)",
            "partner_profile_audit(partner_id,partner_version)",
            "property_listing(office_id,source_reference)",
            "property_listing(created_by_admin_id,client_request_id)",
            "property_listing_audit(listing_id,listing_version)",
            "bm_photo_collection(campaign_id)",
            "bm_photo_collection(partner_id)",
            "bm_photo_collection(listing_id)",
            "bm_photo_asset(id,collection_id)",
            "bm_photo_revision(collection_id,target_version)",
            "bm_photo_revision_item(collection_id,revision,asset_id)",
            "bm_photo_operation(collection_id,actor_admin_id,kind,client_request_id)",
            "bm_photo_cleanup_intent(upload_key)",
            // V79 report_publication(34)
            "report_publication(report_id,version)",
            // V88 residence_evidence(221)
            "residence_evidence_file(upload_key)",
            "residence_evidence_file(object_key)",
            "identity_verification_request(application_id)",
            "field_photo_draft(client_request_id)",
            "field_photo_draft(apply_request_id)",
            "field_photo_draft_suggestion(draft_id,checklist_item_id)",
            "field_photo_draft_observation(draft_id,observation_id)",
            "service_metric_event(member_id,origin,event_id)",
            "bm_inquiry(member_id,request_id)",
            "bm_inquiry_action(inquiry_id,request_id)",
            "business_performance_event(member_id,event_id)",
            "bm_billing_contract(business_id,reference,contract_version)",
            "bm_billing_contract(business_id,id)",
            "bm_billing_invoice(contract_id,period_from,period_to)",
            "bm_billing_source(source_id)",
            "bm_billing_payment(reversal_of)",
            "bm_billing_operation(business_id,request_id)",
            // V112 report_publication_text_override(32 BE-010)
            "report_publication_text_override(report_id,field_key)",
            // V114 report_rating(243 MENTOR-02)
            "report_rating(report_id,member_id)",
            // V115 tts_job(291 AI-019): 같은 목소리+문장(해시)은 하나만
            "tts_job(text_hash)"
    );

    private static final Set<String> EXPECTED_CHECKS = Set.of(
            "follow.follow_check",
            "apartment.apartment_household_count_check",
            "apartment.apartment_parking_space_count_check",
            "apartment.apartment_completion_year_month_check",
            "study.study_capacity_check",
            "study.study_goal_check",
            "schedule.schedule_check",
            "file_meta.file_meta_size_bytes_check",
            "field_participant.field_participant_stay_duration_sec_check",
            "checklist_item.checklist_item_title_check",
            "post.post_view_count_check",
            "post.post_check",
            "post.ck_post_board_type",
            "post.ck_post_recruit_study",
            "post.ck_post_status",
            "post.ck_post_title_not_blank",
            "post.ck_post_content_length",
            "post.ck_post_origin",
            "chatbot_message.chatbot_message_role_check",
            "chatbot_message.chatbot_message_status_check",
            "chatbot_message.chatbot_message_check",
            "chatbot_message.chatbot_message_check1",
            "stt_job.ck_stt_job_status",
            "stt_job.ck_stt_job_retry_count",
            "stt_job.ck_stt_job_dispatch_count",
            "stt_job_attempt.ck_stt_job_attempt_no",
            "stt_job_attempt.ck_stt_job_attempt_request_type",
            "stt_job_attempt.ck_stt_job_attempt_status",
            "stt_dispatch_outbox.ck_stt_dispatch_outbox_attempt_no",
            "stt_dispatch_outbox.ck_stt_dispatch_outbox_attempt_count",
            "stt_dispatch_outbox.ck_stt_dispatch_outbox_status",
            "stt_audio_cleanup_job.ck_stt_audio_cleanup_attempt_count",
            "stt_audio_cleanup_job.ck_stt_audio_cleanup_status",
            "report.ck_report_processing_attempt",
            "report.ck_report_processing_token_hash",
            "report.ck_report_complete_payload_hash",
            "report.ck_report_fail_code",
            "report.ck_report_fail_payload_hash",
            "field_visit_route.ck_route_distance",
            "field_visit_route.ck_route_duration",
            "field_visit_route_waypoint.ck_route_waypoint_sequence",
            "field_visit_route_waypoint.ck_route_waypoint_name",
            "field_visit_route_waypoint.ck_route_waypoint_lat",
            "field_visit_route_waypoint.ck_route_waypoint_lng",
            "apartment_image.chk_apartment_image_sha256",
            "apartment_image.chk_apartment_image_match_confidence",
            "member_review.ck_member_review_rating",
            "member_review.ck_member_review_not_self",
            "member_review.ck_member_review_status",
            "checklist_generation_progress.checklist_generation_progress_status_check",
            "checklist_generation_progress.checklist_generation_progress_progress_rate_check",
            "apartment_transaction.ck_apartment_transaction_match_method",
            "apartment_ingest_task.ck_apartment_ingest_task_run_key",
            "apartment_ingest_task.ck_apartment_ingest_task_lawd_code",
            "apartment_ingest_task.ck_apartment_ingest_task_status",
            "apartment_ingest_task.ck_apartment_ingest_task_counts",
            "transaction_ingest_task.ck_transaction_ingest_task_run_key",
            "transaction_ingest_task.ck_transaction_ingest_task_lawd_code",
            "transaction_ingest_task.ck_transaction_ingest_task_deal_ym",
            "transaction_ingest_task.ck_transaction_ingest_task_status",
            "transaction_ingest_task.ck_transaction_ingest_task_counts",
            "ingest_gap.ck_ingest_gap_data_type",
            "ingest_gap.ck_ingest_gap_task_type",
            "ingest_gap.ck_ingest_gap_status",
            "ingest_gap.ck_ingest_gap_resolved_by",
            "ingest_gap.ck_ingest_gap_resolution",
            "apartment.ck_apartment_source",
            "apartment.ck_apartment_source_complex_code",
            "apartment_kapt_link_decision.ck_apartment_kapt_link_decision_decision",
            "apartment_kapt_link_decision.ck_apartment_kapt_link_decision_converted",
            "apartment_kapt_link_decision.ck_apartment_kapt_link_decision_kapt_code",
            "apartment_kapt_alias.ck_apartment_kapt_alias_role",
            "apartment_kapt_alias.ck_apartment_kapt_alias_kapt_code",
            "apartment_kapt_alias.ck_apartment_kapt_alias_counts",
            "apartment_merge_history.ck_apartment_merge_history_absorbed",
            "transaction_source_record.ck_transaction_source_record_content_hash",
            "transaction_source_record.ck_transaction_source_record_seen_count",
            "ingest_exclusion_rule.ck_ingest_exclusion_rule_scope",
            "ingest_exclusion_rule.ck_ingest_exclusion_rule_target",
            "ingest_exclusion_rule.ck_ingest_exclusion_rule_reason",
            "ingest_exclusion_rule.ck_ingest_exclusion_rule_actor",
            "ingest_exclusion_rule.ck_ingest_exclusion_rule_deletion",
            "transaction_ingest_task.ck_transaction_ingest_task_excluded_count",
            "transaction_link_review.ck_transaction_link_review_status",
            "transaction_link_review.ck_transaction_link_review_reviewed_by",
            "transaction_relink_history.ck_transaction_relink_history_operation",
            "transaction_relink_history.ck_transaction_relink_history_status",
            "transaction_relink_history.ck_transaction_relink_history_scope",
            "transaction_relink_history.ck_transaction_relink_history_reason",
            "transaction_relink_history.ck_transaction_relink_history_requested_by",
            "transaction_relink_history.ck_transaction_relink_history_progress",
            "transaction_relink_history.ck_transaction_relink_history_finished",
            "transaction_relink_history.ck_transaction_relink_history_succeeded",
            "transaction_relink_item.ck_transaction_relink_item_result",
            "transaction_relink_item.ck_transaction_relink_item_detached",
            // V73: 수동 단지 삭제·이관 이력(2026-10-26 결정 D1)
            "apartment_transfer_history.ck_apartment_transfer_history_target",
            "apartment_transfer_history.ck_apartment_transfer_history_reason",
            "member_withdrawal.member_withdrawal_channel_check",
            "member_withdrawal.member_withdrawal_status_check",
            "member_withdrawal.member_withdrawal_check",
            "file_derivative.ck_file_derivative_kind",
            "file_derivative.ck_file_derivative_status",
            "file_derivative.ck_file_derivative_version_positive",
            "file_derivative.ck_file_derivative_not_self",
            "file_derivative.ck_file_derivative_ready_has_file",
            "ai_execution_run.ck_ai_execution_run_feature_type",
            "ai_execution_run.ck_ai_execution_run_trigger_type",
            "ai_execution_run.ck_ai_execution_run_status",
            "ai_execution_run.ck_ai_execution_run_fallback_tier",
            "ai_execution_run.ck_ai_execution_run_attempt_count",
            "ai_execution_attempt.ck_ai_execution_attempt_attempt_no",
            "ai_execution_attempt.ck_ai_execution_attempt_attempt_kind",
            "ai_execution_attempt.ck_ai_execution_attempt_status",
            "apartment_review_pending.ck_apartment_review_pending_status",
            "photo_job.ck_photo_job_stage",
            "photo_job.ck_photo_job_status",
            "photo_job.ck_photo_job_attempt_no",
            "photo_job.ck_photo_job_retry_count",
            "photo_job.ck_photo_job_dispatch_count",
            "photo_job.ck_photo_job_quality_verdict",
            "photo_job.ck_photo_job_caption_policy",
            "photo_job.ck_photo_job_user_decision",
            "photo_job.ck_photo_job_review_has_verdict",
            "photo_job_outbox.ck_photo_job_outbox_attempt_no",
            "photo_job_outbox.ck_photo_job_outbox_attempt_count",
            "photo_job_outbox.ck_photo_job_outbox_status",
            "file_derivative.ck_file_derivative_attempt_count_non_negative",
            "file_derivative.ck_file_derivative_lease_complete",
            // V48 admin_account(211)
            "admin_account.ck_admin_account_status",
            "admin_account_permission.ck_admin_account_permission_permission",
            "admin_audit_log.ck_admin_audit_log_action",
            // V57 content_report(102)
            "content_report.ck_content_report_target_type",
            "content_report.ck_content_report_reason",
            "content_report.ck_content_report_status",
            "content_report.ck_content_report_source",
            "field_record.ck_field_record_voice_source",
            // V59 member_block(106)
            "member_block.ck_member_block_not_self",
            // V78 apartment_review(214)
            "apartment_review.ck_apartment_review_rating",
            "apartment_review.ck_apartment_review_experience_type",
            "apartment_review.ck_apartment_review_status",
            "apartment_review.ck_apartment_review_deleted_reason",
            // V79 report_publication(34)
            "report_publication.ck_report_publication_version",
            "report_publication.ck_report_publication_status",
            // V80 report_publication 철회(36)
            "report_publication.ck_report_publication_withdrawal",
            // V88 residence_evidence(221)
            "residence_evidence_file.ck_residence_evidence_file_status",
            "residence_evidence_file.ck_residence_evidence_file_size",
            "residence_evidence_file.ck_residence_evidence_file_stored_key",
            "residence_evidence_file.ck_residence_evidence_file_destroyed",
            "residence_evidence_file.ck_residence_evidence_file_reason",
            "residence_evidence_access_log.ck_residence_evidence_access_log_action",
            // V103 location ledger(127)
            "location_consent_event.ck_location_consent_event_type",
            "location_usage_ledger.ck_location_usage_ledger_purpose",
            "location_usage_ledger.ck_location_usage_ledger_processing",
            "location_usage_ledger.ck_location_usage_ledger_recipient",
            "location_usage_ledger.ck_location_usage_ledger_outcome",
            "location_usage_ledger.ck_location_usage_ledger_consent_state",
            "location_usage_ledger.ck_location_usage_ledger_consent_ref",
            "location_ledger_view_audit.ck_location_ledger_view_audit_action"
    );

    private static final Set<String> EXPECTED_INDEXES = Set.of(
            "idx_apartment_district", "idx_apartment_dong", "idx_apartment_coord",
            "idx_apartment_name_trgm", "idx_apartment_address_trgm",
            "idx_apartment_dong_trgm", "idx_apartment_location_gist",
            "idx_transaction_recent", "idx_apartment_favorite_member",
            "idx_study_apartment_status", "idx_study_member_member_status",
            "idx_schedule_start", "idx_file_meta_expiry", "idx_chat_message_study",
            "idx_notification_recipient", "idx_notification_target",
            "idx_field_participant_member", "idx_field_record_author",
            "idx_field_record_item", "idx_report_apartment_status",
            "idx_report_favorite_member", "idx_report_evidence_report",
            "idx_post_board_recent", "idx_post_hot_candidates", "idx_post_author",
            "uq_post_auto_report_per_report", "idx_post_comment_post",
            "idx_post_comment_author", "idx_post_like_post",
            "idx_post_attachment_post", "idx_post_search_trgm", "idx_follow_follower",
            "idx_chatbot_conversation_member", "idx_chatbot_message_conv",
            "idx_chatbot_message_processing", "uq_chat_message_sender_client_message",
            "idx_stt_job_member_status", "idx_stt_job_study_status",
            "idx_stt_job_attempt_job", "uq_post_attachment_file",
            "idx_study_notice_active_study_id_id", "idx_field_visit_start_request_session",
            "idx_post_comment_post_created_active", "idx_stt_dispatch_outbox_ready",
            "idx_stt_audio_cleanup_ready", "idx_route_waypoint_item_checklist_item",
            "idx_field_visit_close_vote_session_id", "idx_notification_recipient_read_sent",
            "idx_member_review_reviewee_created",
            // V40: 살아 있는 수동 매칭 규칙끼리만 (apt_seq, apt_dong) 중복 금지(V38 UNIQUE 제약 대체)
            "uq_apartment_match_rule_active_apt_seq_dong",
            // V69: 같은 시군구의 수동 단지 조회(동기화 보류 판정·관리자 목록)
            "idx_apartment_district_source",
            // V70: 병합 별칭(아파트당 PRIMARY 1개)·별칭 아파트별 조회·병합 이력 대표별 조회
            "uq_apartment_kapt_alias_primary",
            "idx_apartment_kapt_alias_apartment",
            "idx_apartment_merge_history_representative",
            // V71: 실거래 원문 연결 키, 살아 있는 제외 규칙 대상 중복 금지, 제외 규칙별 결손
            "idx_transaction_source_record_dedup_key",
            "idx_transaction_source_record_gap_key",
            "idx_transaction_source_record_lawd_deal_ym",
            "uq_ingest_exclusion_rule_active_transaction",
            "uq_ingest_exclusion_rule_active_complex",
            "idx_ingest_gap_exclusion_rule",
            // V72: 재연결 이력 aptSeq·상태별 조회, 항목 이력별·거래 키별 조회, 원문 aptSeq 최대 id(검수 STALE 판정)
            "idx_transaction_relink_history_apt_seq",
            "idx_transaction_relink_history_status",
            "idx_transaction_relink_item_history",
            "idx_transaction_relink_item_dedup_key",
            "idx_transaction_source_record_apt_seq",
            // V73: 이관 이력 수동 단지별·대상 아파트별 조회
            "idx_apartment_transfer_history_manual",
            "idx_apartment_transfer_history_target",
            "uq_member_withdrawal_member_pending",
            "idx_member_withdrawal_status_purge_scheduled_at",
            "idx_social_account_member_id",
            "idx_follow_following_id",
            // V74: 탈퇴 파기 member_block blocked_id 단독 조건
            "idx_member_block_blocked_id",
            "idx_file_derivative_source_file_id",
            "idx_ai_execution_run_feature_requested",
            "idx_ai_execution_run_status_requested",
            "idx_ai_execution_run_report",
            "idx_ai_execution_run_session_member",
            "idx_ai_execution_event_run_occurred",
            "uq_ai_execution_open_report",
            "idx_apartment_review_pending_member_status",
            "idx_photo_job_status_dispatched",
            "idx_photo_job_status_updated",
            "idx_photo_job_outbox_ready",
            "idx_file_derivative_claimable",
            // V48 admin_account(211)
            "idx_admin_audit_log_admin_account_created",
            // V57 content_report(102)
            "idx_content_report_target",
            // V78 apartment_review(214)
            "uq_apartment_review_member_apartment_live",
            "idx_apartment_review_apartment_published",
            // V79 report_publication(34)
            "uq_report_publication_report_live",
            // V88 residence_evidence(221)
            "idx_residence_evidence_file_destroy_due",
            "idx_residence_evidence_file_member",
            "idx_residence_evidence_access_log_file",
            "idx_residence_evidence_access_log_admin",
            "idx_residence_evidence_access_log_created",
            // V102 apartment_visit_certification_override(215)
            "idx_apartment_visit_certification_override_member_apartment",
            "idx_apartment_visit_certification_access_log_member",
            "idx_apartment_visit_certification_access_log_admin",
            // V103 location ledger(127)
            "idx_location_consent_event_member",
            "idx_location_usage_ledger_member",
            "idx_location_usage_ledger_occurred",
            "idx_location_ledger_view_audit_member",
            "idx_location_ledger_view_audit_admin",
            "idx_location_ledger_view_audit_created",
            // V105 moderation_decision·member_sanction(105)
            "idx_moderation_decision_target",
            "idx_member_sanction_member",
            // V109 residence_application(218)
            "uq_residence_application_open_member",
            "uq_residence_application_approved_member",
            "idx_residence_application_apartment_member",
            // V110 partner inquiry progress(184)
            "idx_bm_inquiry_partner_history"
    );

    private static final Map<String, List<String>> EXPECTED_CHECK_FRAGMENTS = Map.ofEntries(
            Map.entry("follow.follow_check", List.of("follower_id", "following_id", "<>")),
            Map.entry("apartment.apartment_household_count_check", List.of("household_count", ">= 0")),
            Map.entry("apartment.apartment_parking_space_count_check", List.of("parking_space_count", ">= 0")),
            Map.entry("apartment.apartment_completion_year_month_check", List.of("completion_year_month", "^[0-9]{4}-")),
            Map.entry("study.study_capacity_check", List.of("capacity", "> 0")),
            Map.entry("study.study_goal_check", List.of("btrim", "goal", "<>")),
            Map.entry("schedule.schedule_check", List.of("end_at", "start_at", ">=")),
            Map.entry("file_meta.file_meta_size_bytes_check", List.of("size_bytes", ">= 0")),
            Map.entry("field_participant.field_participant_stay_duration_sec_check", List.of("stay_duration_sec", ">= 0")),
            Map.entry("checklist_item.checklist_item_title_check", List.of("btrim", "title", "<>")),
            Map.entry("post.post_view_count_check", List.of("view_count", ">= 0")),
            Map.entry("post.post_check", List.of("is_auto_report", "report_id", "information")),
            Map.entry("post.ck_post_board_type", List.of("board_type", "information", "free")),
            Map.entry("post.ck_post_status", List.of("status", "active", "hidden")),
            Map.entry("post.ck_post_title_not_blank", List.of("char_length", "btrim", "title", ">= 1", "<= 200")),
            Map.entry("post.ck_post_content_length", List.of("content is not null", "char_length", "btrim", ">= 1", "<= 5000")),
            Map.entry("post.ck_post_origin", List.of("is_auto_report", "author_id", "report_id", "information")),
            Map.entry("chatbot_message.chatbot_message_role_check", List.of("role", "user", "assistant")),
            Map.entry("chatbot_message.chatbot_message_status_check", List.of("status", "pending", "processing", "completed", "failed")),
            Map.entry("chatbot_message.chatbot_message_check", List.of("role", "status", "content", "assistant")),
            Map.entry("chatbot_message.chatbot_message_check1", List.of("status", "failed", "fail_reason")),
            Map.entry("stt_job.ck_stt_job_status", List.of("status", "pending", "processing", "done", "failed")),
            Map.entry("stt_job.ck_stt_job_retry_count", List.of("retry_count", ">= 0")),
            Map.entry("stt_job.ck_stt_job_dispatch_count", List.of("dispatch_count", ">= 0")),
            Map.entry("stt_job_attempt.ck_stt_job_attempt_no", List.of("attempt_no", ">= 1")),
            Map.entry("stt_job_attempt.ck_stt_job_attempt_request_type", List.of("request_type", "initial", "retry")),
            Map.entry("stt_job_attempt.ck_stt_job_attempt_status", List.of("status", "pending", "processing", "done", "failed")),
            Map.entry("stt_dispatch_outbox.ck_stt_dispatch_outbox_attempt_no", List.of("attempt_no", ">= 1")),
            Map.entry("stt_dispatch_outbox.ck_stt_dispatch_outbox_attempt_count", List.of("attempt_count", ">= 0")),
            Map.entry("stt_dispatch_outbox.ck_stt_dispatch_outbox_status", List.of("status", "pending", "published", "failed")),
            Map.entry("stt_audio_cleanup_job.ck_stt_audio_cleanup_attempt_count", List.of("attempt_count", ">= 0")),
            Map.entry("stt_audio_cleanup_job.ck_stt_audio_cleanup_status", List.of("status", "pending", "completed", "failed")),
            Map.entry("report.ck_report_processing_attempt", List.of("processing_attempt", ">= 0")),
            Map.entry("report.ck_report_processing_token_hash", List.of("processing_token_hash", "^[0-9a-f]{64}$")),
            Map.entry("report.ck_report_complete_payload_hash", List.of("complete_payload_hash", "^[0-9a-f]{64}$")),
            Map.entry("report.ck_report_fail_code", List.of("fail_code", "^[a-z][a-z0-9_]{0,99}$")),
            Map.entry("report.ck_report_fail_payload_hash", List.of("fail_payload_hash", "^[0-9a-f]{64}$")),
            Map.entry("field_visit_route.ck_route_distance", List.of("total_distance_meters", ">= 0")),
            Map.entry("field_visit_route.ck_route_duration", List.of("estimated_duration_minutes", ">= 0")),
            Map.entry("field_visit_route_waypoint.ck_route_waypoint_sequence", List.of("sequence", ">= 1")),
            Map.entry("field_visit_route_waypoint.ck_route_waypoint_name", List.of("btrim", "name", "<>")),
            Map.entry("field_visit_route_waypoint.ck_route_waypoint_lat", List.of("latitude", "-90", "90")),
            Map.entry("field_visit_route_waypoint.ck_route_waypoint_lng", List.of("longitude", "-180", "180")),
            Map.entry("apartment_image.chk_apartment_image_sha256", List.of("sha256", "^[0-9a-f]{64}$")),
            Map.entry("apartment_image.chk_apartment_image_match_confidence", List.of("match_confidence", "high", "medium", "low")),
            Map.entry("member_review.ck_member_review_rating", List.of("rating", "1", "5")),
            Map.entry("member_review.ck_member_review_not_self", List.of("reviewer_id", "reviewee_id", "<>")),
            Map.entry("member_review.ck_member_review_status", List.of("status", "published", "hidden")),
            Map.entry("checklist_generation_progress.checklist_generation_progress_status_check", List.of("status", "in_progress", "done", "failed")),
            Map.entry("checklist_generation_progress.checklist_generation_progress_progress_rate_check", List.of("progress_rate", "0", "100")),
            Map.entry("apartment_transaction.ck_apartment_transaction_match_method", List.of("match_method is null", "manual_rule", "road_address", "name", "name_partial")),
            Map.entry("apartment_ingest_task.ck_apartment_ingest_task_run_key", List.of("run_key", "^[0-9]{8}_[0-9]{3}$")),
            Map.entry("apartment_ingest_task.ck_apartment_ingest_task_lawd_code", List.of("lawd_code", "^[0-9]{5}$")),
            Map.entry("apartment_ingest_task.ck_apartment_ingest_task_status", List.of("status", "pending", "running", "done", "failed")),
            Map.entry("apartment_ingest_task.ck_apartment_ingest_task_counts", List.of("fetched_count >= 0", "inserted_count >= 0", "updated_count >= 0", "gap_count >= 0", "retry_count >= 0")),
            Map.entry("transaction_ingest_task.ck_transaction_ingest_task_run_key", List.of("run_key", "^[0-9]{8}_[0-9]{3}$")),
            Map.entry("transaction_ingest_task.ck_transaction_ingest_task_lawd_code", List.of("lawd_code", "^[0-9]{5}$")),
            Map.entry("transaction_ingest_task.ck_transaction_ingest_task_deal_ym", List.of("deal_ym", "^[0-9]{4}(0[1-9]|1[0-2])$")),
            Map.entry("transaction_ingest_task.ck_transaction_ingest_task_status", List.of("status", "pending", "running", "done", "failed")),
            Map.entry("transaction_ingest_task.ck_transaction_ingest_task_counts", List.of("fetched_count >= 0", "matched_count >= 0", "inserted_count >= 0", "updated_count >= 0", "gap_count >= 0", "page_count >= 0", "retry_count >= 0")),
            Map.entry("ingest_gap.ck_ingest_gap_data_type", List.of("data_type", "apartment", "transaction")),
            Map.entry("ingest_gap.ck_ingest_gap_task_type", List.of("task_type is null", "apartment_ingest", "transaction_ingest", "gap_reprocess")),
            Map.entry("ingest_gap.ck_ingest_gap_status", List.of("status", "pending", "resolved", "ignored")),
            Map.entry("ingest_gap.ck_ingest_gap_resolved_by", List.of("resolved_by", "^(batch|admin:[0-9]+)$")),
            Map.entry("ingest_gap.ck_ingest_gap_resolution", List.of("status", "pending", "resolved_at is null", "resolved_by is null", "resolved_at is not null", "resolved_by is not null")),
            Map.entry("apartment.ck_apartment_source", List.of("source", "kapt", "manual")),
            Map.entry("apartment.ck_apartment_source_complex_code", List.of("source", "'manual'", "complex_code", "~~", "'manual-%'")),
            Map.entry("apartment_kapt_link_decision.ck_apartment_kapt_link_decision_decision", List.of("decision", "converted", "distinct")),
            Map.entry("apartment_kapt_link_decision.ck_apartment_kapt_link_decision_converted", List.of("decision", "converted", "apartment_id is not null")),
            Map.entry("apartment_kapt_link_decision.ck_apartment_kapt_link_decision_kapt_code", List.of("kapt_code", "!~~", "'manual-%'")),
            Map.entry("apartment_kapt_alias.ck_apartment_kapt_alias_role", List.of("role", "primary", "absorbed")),
            Map.entry("apartment_kapt_alias.ck_apartment_kapt_alias_kapt_code", List.of("kapt_code", "!~~", "'manual-%'")),
            Map.entry("apartment_kapt_alias.ck_apartment_kapt_alias_counts", List.of("household_count", ">= 0", "parking_space_count")),
            Map.entry("apartment_merge_history.ck_apartment_merge_history_absorbed", List.of("cardinality", "absorbed_apartment_ids", ">= 1", "<= 5")),
            Map.entry("transaction_source_record.ck_transaction_source_record_content_hash", List.of("content_hash", "^[0-9a-f]{64}$")),
            Map.entry("transaction_source_record.ck_transaction_source_record_seen_count", List.of("seen_count >= 1")),
            Map.entry("ingest_exclusion_rule.ck_ingest_exclusion_rule_scope", List.of("scope", "transaction", "complex")),
            Map.entry("ingest_exclusion_rule.ck_ingest_exclusion_rule_target", List.of("scope", "gap_key is not null", "apt_seq is null", "apt_dong is null", "gap_key is null", "apt_seq is not null", "apt_dong is not null")),
            Map.entry("ingest_exclusion_rule.ck_ingest_exclusion_rule_reason", List.of("char_length", "btrim", "reason", ">= 1", "<= 500")),
            Map.entry("ingest_exclusion_rule.ck_ingest_exclusion_rule_actor", List.of("created_by", "^admin:[0-9]+$", "deleted_by is null")),
            Map.entry("ingest_exclusion_rule.ck_ingest_exclusion_rule_deletion", List.of("deleted_at is null", "deleted_by is null")),
            Map.entry("transaction_ingest_task.ck_transaction_ingest_task_excluded_count", List.of("excluded_count >= 0")),
            Map.entry("transaction_link_review.ck_transaction_link_review_status", List.of("status", "unreviewed", "confirmed", "on_hold")),
            Map.entry("transaction_link_review.ck_transaction_link_review_reviewed_by", List.of("reviewed_by", "^admin:[0-9]+$")),
            Map.entry("transaction_relink_history.ck_transaction_relink_history_operation", List.of("operation", "rule_apply", "rule_update", "rule_release", "rematch", "name_partial_conversion")),
            Map.entry("transaction_relink_history.ck_transaction_relink_history_status", List.of("status", "running", "succeeded", "partial", "failed")),
            Map.entry("transaction_relink_history.ck_transaction_relink_history_scope", List.of("operation", "name_partial_conversion", "apt_seq is null", "apt_dong is null", "apt_seq is not null", "apt_dong is not null")),
            Map.entry("transaction_relink_history.ck_transaction_relink_history_reason", List.of("char_length", "btrim", "reason", ">= 1", "<= 500")),
            Map.entry("transaction_relink_history.ck_transaction_relink_history_requested_by", List.of("requested_by", "^admin:[0-9]+$")),
            Map.entry("transaction_relink_history.ck_transaction_relink_history_progress", List.of("last_transaction_id >= 0", "attempt_count >= 1")),
            Map.entry("transaction_relink_history.ck_transaction_relink_history_finished", List.of("status", "running", "finished_at is null")),
            Map.entry("transaction_relink_history.ck_transaction_relink_history_succeeded", List.of("status", "succeeded", "transactions_done", "recovery_done", "rule_changed")),
            Map.entry("transaction_relink_item.ck_transaction_relink_item_result", List.of("result", "relinked", "detached", "unchanged", "skipped_no_source")),
            Map.entry("transaction_relink_item.ck_transaction_relink_item_detached", List.of("result", "detached", "after_apartment_id is null", "gap_reason_code is not null")),
            Map.entry("apartment_transfer_history.ck_apartment_transfer_history_target", List.of("manual_apartment_id", "<>", "target_apartment_id")),
            Map.entry("apartment_transfer_history.ck_apartment_transfer_history_reason", List.of("char_length", "btrim", "reason", ">= 1", "<= 500")),
            Map.entry("member_withdrawal.member_withdrawal_channel_check", List.of("channel", "app", "web")),
            Map.entry("member_withdrawal.member_withdrawal_status_check", List.of("status", "pending", "cancelled", "completed")),
            Map.entry("member_withdrawal.member_withdrawal_check", List.of("purge_scheduled_at", ">", "requested_at")),
            Map.entry("file_derivative.ck_file_derivative_kind", List.of("derivative_kind", "public_redacted", "thumbnail")),
            Map.entry("file_derivative.ck_file_derivative_status", List.of("status", "pending", "ready", "review_required", "failed")),
            Map.entry("file_derivative.ck_file_derivative_version_positive", List.of("version >= 1")),
            Map.entry("file_derivative.ck_file_derivative_not_self", List.of("derivative_file_id is null", "derivative_file_id <> source_file_id")),
            Map.entry("file_derivative.ck_file_derivative_ready_has_file", List.of("status", "ready", "review_required", "derivative_file_id is not null")),
            Map.entry("ai_execution_run.ck_ai_execution_run_feature_type", List.of("feature_type", "checklist", "report")),
            Map.entry("ai_execution_run.ck_ai_execution_run_trigger_type", List.of("trigger_type", "user_request", "user_retry", "unknown")),
            Map.entry("ai_execution_run.ck_ai_execution_run_status", List.of("status", "pending", "in_progress", "succeeded", "failed")),
            Map.entry("ai_execution_run.ck_ai_execution_run_fallback_tier", List.of("fallback_tier", "none", "catalog", "hardcoded", "deterministic")),
            Map.entry("ai_execution_run.ck_ai_execution_run_attempt_count", List.of("attempt_count >= 0")),
            Map.entry("ai_execution_attempt.ck_ai_execution_attempt_attempt_no", List.of("attempt_no >= 1")),
            Map.entry("ai_execution_attempt.ck_ai_execution_attempt_attempt_kind", List.of("attempt_kind", "first", "retry", "lease_reclaim")),
            Map.entry("ai_execution_attempt.ck_ai_execution_attempt_status", List.of("status", "in_progress", "succeeded", "failed")),
            Map.entry("apartment_review_pending.ck_apartment_review_pending_status", List.of("status", "pending", "completed", "voided")),
            Map.entry("photo_job.ck_photo_job_stage", List.of("stage", "quality_check", "observation", "item_suggestion")),
            Map.entry("photo_job.ck_photo_job_status", List.of("status", "pending", "processing", "review_required", "completed", "failed", "canceled")),
            Map.entry("photo_job.ck_photo_job_attempt_no", List.of("attempt_no >= 1")),
            Map.entry("photo_job.ck_photo_job_retry_count", List.of("retry_count >= 0")),
            Map.entry("photo_job.ck_photo_job_dispatch_count", List.of("dispatch_count >= 0")),
            Map.entry("photo_job.ck_photo_job_quality_verdict", List.of("quality_verdict is null", "ok", "retake_recommended")),
            Map.entry("photo_job.ck_photo_job_caption_policy", List.of("caption_policy is null", "normal", "uncertain_only")),
            Map.entry("photo_job.ck_photo_job_user_decision", List.of("user_decision is null", "retake", "use_as_is")),
            Map.entry("photo_job.ck_photo_job_review_has_verdict", List.of("status", "review_required", "quality_verdict is not null")),
            Map.entry("photo_job_outbox.ck_photo_job_outbox_attempt_no", List.of("attempt_no >= 1")),
            Map.entry("photo_job_outbox.ck_photo_job_outbox_attempt_count", List.of("attempt_count >= 0")),
            Map.entry("photo_job_outbox.ck_photo_job_outbox_status", List.of("status", "pending", "published", "failed")),
            Map.entry("file_derivative.ck_file_derivative_attempt_count_non_negative", List.of("attempt_count >= 0")),
            Map.entry("file_derivative.ck_file_derivative_lease_complete", List.of("lease_token is null", "lease_expires_at is null")),
            // V48 admin_account(211)
            Map.entry("admin_account.ck_admin_account_status", List.of("status", "active", "disabled")),
            Map.entry("admin_account_permission.ck_admin_account_permission_permission", List.of("permission", "community", "bm", "apartment", "review", "ai_ops")),
            Map.entry("admin_audit_log.ck_admin_audit_log_action", List.of("action", "login_succeeded", "login_failed", "login_locked", "logout", "report_target_viewed")),
            // V57 content_report(102)
            Map.entry("content_report.ck_content_report_target_type", List.of("target_type", "post", "comment", "chat_message", "member_review", "ai_report", "chatbot_answer", "apartment_review", "'message'", "presale_campaign", "partner_profile", "property_listing")), // 'message'는 V92(147), BM 3종은 V99(175)
            Map.entry("content_report.ck_content_report_reason", List.of("reason", "abuse", "spam", "sexual_illegal", "impersonation", "privacy", "misinformation", "other")),
            Map.entry("content_report.ck_content_report_status", List.of("status", "received", "in_review", "actioned", "dismissed")),
            Map.entry("content_report.ck_content_report_source", List.of("source", "member", "auto_moderation", "reporter_id")),
            Map.entry("field_record.ck_field_record_voice_source", List.of("source_record_id", "source_version", "source_spans", "text", "array")),
            // V59 member_block(106)
            Map.entry("member_block.ck_member_block_not_self", List.of("blocker_id", "blocked_id", "<>")),
            // V78 apartment_review(214)
            Map.entry("apartment_review.ck_apartment_review_rating", List.of("rating >=", "rating <=", "trunc")),
            Map.entry("apartment_review.ck_apartment_review_experience_type", List.of("experience_type", "visited", "resident")),
            Map.entry("apartment_review.ck_apartment_review_status", List.of("status", "published", "hidden", "deleted")),
            Map.entry("apartment_review.ck_apartment_review_deleted_reason", List.of("deleted_reason", "author", "withdrawal", "merge")),
            // V79 report_publication(34)
            Map.entry("report_publication.ck_report_publication_version", List.of("version >= 1")),
            Map.entry("report_publication.ck_report_publication_status", List.of("status", "published", "withdrawn")),
            // V80 report_publication 철회(36)
            Map.entry("report_publication.ck_report_publication_withdrawal",
                    List.of("withdrawn_at is not null", "withdrawn_by is not null", "leader", "consent_revoked", "photo_revoked")),
            // V88 residence_evidence(221)
            Map.entry("residence_evidence_file.ck_residence_evidence_file_status", List.of("status", "pending", "stored", "destroyed")),
            Map.entry("residence_evidence_file.ck_residence_evidence_file_size", List.of("size_bytes > 0")),
            Map.entry("residence_evidence_file.ck_residence_evidence_file_stored_key", List.of("status", "<>", "stored", "object_key is not null")),
            Map.entry("residence_evidence_file.ck_residence_evidence_file_destroyed", List.of("status", "destroyed", "destroyed_at is not null")),
            Map.entry("residence_evidence_file.ck_residence_evidence_file_reason",
                    List.of("destroy_reason is null", "upload_abandoned", "retention_expired", "canceled", "member_purged")),
            Map.entry("residence_evidence_access_log.ck_residence_evidence_access_log_action",
                    List.of("action", "evidence_viewed", "evidence_view_denied")),
            // V103 location ledger(127)
            Map.entry("location_consent_event.ck_location_consent_event_type", List.of("event_type", "agreed", "withdrawn")),
            Map.entry("location_usage_ledger.ck_location_usage_ledger_purpose",
                    List.of("purpose", "field_visit_start_check", "home_weather", "apartment_nearby_search", "chatbot_location")),
            Map.entry("location_usage_ledger.ck_location_usage_ledger_processing", List.of("processing_type", "use", "provide")),
            Map.entry("location_usage_ledger.ck_location_usage_ledger_recipient", List.of("processing_type", "provide", "recipient is not null")),
            Map.entry("location_usage_ledger.ck_location_usage_ledger_outcome",
                    List.of("outcome", "within_range", "out_of_range", "already_started", "used", "received_unused")),
            Map.entry("location_usage_ledger.ck_location_usage_ledger_consent_state", List.of("consent_state", "agreed", "withdrawn", "none")),
            Map.entry("location_usage_ledger.ck_location_usage_ledger_consent_ref", List.of("consent_state", "none", "consent_event_id is null")),
            Map.entry("location_ledger_view_audit.ck_location_ledger_view_audit_action",
                    List.of("action", "location_ledger_viewed", "location_ledger_view_denied"))
    );

    /** Static expectations from later SQL; never derive expected values from the database under test. */
    private static Map<String,List<String>> laterCheckFragments() {
        var m=new LinkedHashMap<String,List<String>>();
        m.put("apartment_visit_certification_override.ck_apartment_visit_certification_override_action",List.of("action","grant","revoke","clear"));
        m.put("apartment_visit_certification_override.ck_apartment_visit_certification_override_reason",List.of("length","btrim","reason","> 0"));
        m.put("apartment_visit_certification_access_log.ck_apartment_visit_certification_access_log_action",List.of("action","viewed","overridden"));
        // V104 apt_seq_geocode(미매칭 거리 추천)
        m.put("apt_seq_geocode.ck_apt_seq_geocode_status",List.of("status","geocoded","not_found","no_address","skipped_no_apartment","failed"));
        m.put("apt_seq_geocode.ck_apt_seq_geocode_address_kind",List.of("address_kind is null","jibun","road"));
        m.put("apt_seq_geocode.ck_apt_seq_geocode_coordinate",List.of("status","geocoded","longitude is not null","latitude is not null","address_kind is not null"));
        m.put("apt_seq_geocode.ck_apt_seq_geocode_attempt_count",List.of("attempt_count >= 1"));
        // V106 identity verification(217): require the actual guards, not an ignored-table exception.
        m.put("identity_verification_request.identity_verification_request_mode_check",List.of("mode","test","live"));
        m.put("identity_verification_request.identity_verification_request_status_check",List.of("status","pending","verified","claimed","failed","cancelled","expired"));
        m.put("identity_verification_request.ck_identity_expiry",List.of("expires_at > created_at","expires_at <=","created_at","00:10:00"));
        m.put("identity_verification_request.ck_identity_verified_time",List.of("verified_at is null","verified_at >= created_at","verified_at < expires_at"));
        m.put("identity_verification_request.ck_identity_pending",List.of("status","pending","verified_at is null","application_id is null"));
        m.put("identity_verification_request.ck_identity_verified",List.of("status","verified","verified_at is not null","name_ciphertext is not null","application_id is null","destroy_after is not null","destroy_after = expires_at"));
        m.put("identity_verification_request.ck_identity_claimed",List.of("status","claimed","application_id is not null","verified_at is not null","mode","live"));
        m.put("identity_verification_request.ck_identity_name",List.of("name_ciphertext is null","status","verified","claimed","verified_at is not null","destroyed_at is null"));
        m.put("identity_verification_request.ck_identity_decision",List.of("decided_at is null","application_id is not null"));
        m.put("identity_verification_request.ck_identity_destroyed",List.of("destroyed_at is null","name_ciphertext is null"));
        m.put("identity_verification_access.identity_verification_access_action_check",List.of("action","viewed","denied"));
        // Existing V83/V89 and V93-V97: explicit definitions, never blanket exclusions.
        m.put("field_photo_draft.ck_field_photo_draft_status",List.of("status","analyzing","ready","applied","canceled"));
        m.put("field_photo_draft.ck_field_photo_draft_analysis_state",List.of("analysis_state","not_run","running","succeeded","failed","fallback"));
        m.put("field_photo_draft.ck_field_photo_draft_applied",List.of("status","applied","applied_at is not null","apply_request_id is not null","apply_fingerprint is not null"));
        m.put("field_photo_draft.ck_field_photo_draft_canceled",List.of("status","canceled","canceled_at is not null"));
        m.put("field_photo_draft_suggestion.ck_field_photo_draft_suggestion_uncertainty",List.of("uncertainty","low","medium","high"));
        // V107 already enforces exactly one selected/catalog checklist target.
        m.put("field_photo_draft_suggestion.ck_field_photo_draft_suggestion_target",List.of("checklist_item_id is null","<>","item_code is null"));
        m.put("field_record.ck_field_record_photo_draft_source",List.of("source_photo_draft_id is not null","source_observation_id is null","source_photo_draft_id is null","source_type","text","photo"));
        m.put("photo_job.ck_photo_job_target",List.of("field_record_id is null","<>","draft_id is null"));
        m.put("photo_job.ck_photo_job_draft_stage",List.of("draft_id is not null","stage","observation","item_suggestion"));
        m.put("service_metric_event.service_metric_event_origin_check",List.of("origin","client","server"));
        m.put("service_metric_event.service_metric_event_resource_id_check",List.of("resource_id is null","resource_id > 0"));
        m.put("service_metric_event.service_metric_event_check",List.of("expires_at > occurred_at"));
        m.put("bm_inquiry.bm_inquiry_kind_check",List.of("kind","presale","moving","interior","broker_listing"));
        m.put("bm_inquiry.bm_inquiry_resource_id_check",List.of("resource_id > 0"));
        m.put("bm_inquiry.bm_inquiry_lifecycle_check",List.of("lifecycle","active","cancelled","withdrawn","expired","completed"));
        m.put("bm_inquiry.bm_inquiry_contact_status_check",List.of("contact_status","unverified","reachable","unreachable"));
        m.put("bm_inquiry.bm_inquiry_delivery_status_check",List.of("delivery_status","not_delivered","delivered"));
        m.put("bm_inquiry.bm_inquiry_row_version_check",List.of("row_version >= 0"));
        m.put("bm_inquiry.bm_inquiry_deletion_follow_up_check",List.of("deletion_follow_up","none","required","requested","confirmed"));
        m.put("bm_inquiry.bm_inquiry_evidence_retention_days_check",List.of("evidence_retention_days > 0","evidence_retention_days <= 3650"));
        m.put("bm_inquiry.bm_inquiry_check",List.of("lifecycle","active","contact_ciphertext is null"));
        m.put("bm_inquiry.bm_inquiry_check1",List.of("delivery_status","delivered","delivered_at is not null"));
        m.put("bm_inquiry.bm_inquiry_check2",List.of("deletion_follow_up","none","delivery_status","delivered"));
        m.put("bm_inquiry_action.bm_inquiry_action_check",List.of("actor_member_id is null","<>","actor_admin_id is null"));
        m.put("bm_inquiry.ck_inquiry_acceptance",List.of("acceptance_status","pending","accepted","rejected","accepted_at is null","accepted_at is not null","rejected_at is null","rejected_at is not null","delivery_status","delivered"));
        m.put("bm_inquiry.ck_inquiry_validity",List.of("validity_status","pending","valid","invalid","disputed","validity_reason","accepted","reachable","qualified_at is not null","reviewed_at is not null","qualification_policy_version is not null"));
        // V110: explicit catalog definitions; never ignore added inquiry guards.
        m.put("bm_inquiry.ck_partner_progress_stage",List.of("partner_stage","pending","consulting","contracted","completed"));
        m.put("bm_inquiry.ck_partner_progress_confirmation",List.of("partner_member_confirmation","partner_recipient_confirmation","pending","confirmed","rejected"));
        m.put("bm_inquiry.ck_partner_progress_review",List.of("partner_review_status","partner_hold_reason is null","partner_hold_reason is not null","pending","approved","on_hold","disputed","evidence_pending","duplicate","contact_unreachable","schedule_changed","completion_mismatch","contract_mismatch","service_cancelled"));
        m.put("bm_inquiry.ck_partner_progress_completion",List.of("partner_stage","completed","partner_member_confirmation","partner_recipient_confirmation","confirmed","partner_completed_at is not null","partner_review_status","approved","on_hold"));
        m.put("bm_inquiry.ck_partner_progress_kind",List.of("kind","moving","interior","partner_stage","pending","partner_member_confirmation","partner_recipient_confirmation","partner_review_status","partner_service_date is null","partner_evidence_reference is null","partner_completed_at is null"));
        m.put("bm_inquiry_action.ck_inquiry_action_partner_subject",List.of("partner_subject is null","member","recipient","operator"));
        // V112 report_publication_text_override(32 BE-010): 앱은 HIDE만 쓴다(REPLACE는 재동의 정책 결정 후).
        m.put("report_publication_text_override.ck_report_publication_text_override_action",
                List.of("action","hide","replace","replacement_text is null","replacement_text is not null"));
        // V113 checklist_item.item_source(121 AI-014 AC2): 항목 출처, NULL은 기록 없음.
        m.put("checklist_item.ck_checklist_item_source",
                List.of("item_source is null","ai_selected","default_template","user_added"));
        // V114 report_rating(243 MENTOR-02): 별점 1~5.
        m.put("report_rating.ck_report_rating_score",List.of("score",">= 1","<= 5"));
        // V116 post.study_id(249 MENTOR-06): 모집글은 FREE로 저장한다(board_type CHECK는 넓히지 않음).
        m.put("post.ck_post_recruit_study",List.of("study_id is null","board_type","free"));
        // V115 tts_job(291 AI-019): 상태·시도 횟수·빈 문장 금지·완료면 음성 파일 필수.
        m.put("tts_job.ck_tts_job_status",List.of("status","pending","processing","done","failed"));
        m.put("tts_job.ck_tts_job_attempt",List.of("attempt_count >= 0"));
        m.put("tts_job.ck_tts_job_text",List.of("btrim(text_content)"));
        m.put("tts_job.ck_tts_job_done",List.of("done","audio_file_id is not null"));
        m.put("business_metric_grant_audit.business_metric_grant_audit_action_check",List.of("action","grant","revoke"));
        m.put("business_performance_event.business_performance_event_kind_check",List.of("kind","presale","moving","interior","broker_listing"));
        m.put("business_performance_event.business_performance_event_resource_id_check",List.of("resource_id > 0"));
        m.put("business_performance_event.business_performance_event_placement_check",List.of("placement","map","list","detail"));
        m.put("business_performance_event.business_performance_event_event_type_check",List.of("event_type","ad_impression","ad_click","ad_detail_view"));
        m.put("business_performance_event.business_performance_event_quality_check",List.of("quality","qualified","excluded"));
        m.put("business_performance_event.business_performance_event_check",List.of("quality","excluded","exclusion_reason is not null"));
        m.put("business_performance_event.business_performance_event_check1",List.of("event_type","ad_click","quality","qualified","impression_id is not null"));
        m.put("business_performance_event.business_performance_event_check2",List.of("expires_at > occurred_at"));
        m.put("bm_billing_contract.bm_billing_contract_kind_check",List.of("kind","presale","moving","interior","broker"));
        m.put("bm_billing_contract.bm_billing_contract_resource_id_check",List.of("resource_id > 0"));
        m.put("bm_billing_contract.bm_billing_contract_terms_check",List.of("jsonb_typeof(terms)","object"));
        m.put("bm_billing_contract.bm_billing_contract_test_only_check",List.of("test_only"));
        m.put("bm_billing_contract.bm_billing_contract_check",List.of("signed_at is null","signature_evidence is null"));
        m.put("bm_billing_invoice.bm_billing_invoice_kind_check",List.of("kind","presale","moving","interior","broker"));
        m.put("bm_billing_invoice.bm_billing_invoice_resource_id_check",List.of("resource_id > 0"));
        m.put("bm_billing_invoice.bm_billing_invoice_check",List.of("period_to > period_from"));
        m.put("bm_billing_invoice.bm_billing_invoice_quantity_check",List.of("quantity >= 0","quantity <= 1000"));
        m.put("bm_billing_invoice.bm_billing_invoice_net_check",List.of("net >= 0"));
        m.put("bm_billing_invoice.bm_billing_invoice_tax_check",List.of("tax >= 0"));
        m.put("bm_billing_invoice.bm_billing_invoice_test_only_check",List.of("test_only"));
        m.put("bm_billing_invoice.bm_billing_invoice_state_check",List.of("state","draft","issued","held","void"));
        m.put("bm_billing_invoice.bm_billing_invoice_row_version_check",List.of("row_version >= 0"));
        m.put("bm_billing_invoice.bm_billing_invoice_check1",List.of("state","issued","issued_at is not null"));
        m.put("bm_billing_source.bm_billing_source_source_version_check",List.of("source_version >= 0"));
        m.put("bm_billing_adjustment.bm_billing_adjustment_net_delta_check",List.of("net_delta <> 0"));
        m.put("bm_billing_adjustment.bm_billing_adjustment_reason_check",List.of("reason","duplicate","invalid","cancel","dispute_resolution","outage","correction"));
        m.put("bm_billing_payment.bm_billing_payment_amount_check",List.of("amount > 0"));
        m.put("moderation_decision.ck_moderation_decision_result",List.of("result","actioned","dismissed"));
        m.put("moderation_decision.ck_moderation_decision_content_action",List.of("content_action","none","hide","delete","restore"));
        m.put("moderation_decision.ck_moderation_decision_dismissed_no_action",List.of("result","actioned","content_action","none"));
        m.put("moderation_decision.ck_moderation_decision_reason",List.of("dismissed","restore","reason_code is not null","abuse","other"));
        m.put("moderation_decision.ck_moderation_decision_report_count",List.of("report_count",">= 0"));
        m.put("member_sanction.ck_member_sanction_type",List.of("sanction_type","warning","communication_restriction"));
        m.put("member_sanction.ck_member_sanction_reason",List.of("reason_code","abuse","other"));
        m.put("member_sanction.ck_member_sanction_period",List.of("warning","ends_at is null","ends_at > starts_at"));
        m.put("member_sanction.ck_member_sanction_release",List.of("released_at is null","released_by_admin_id is null"));
        // V109 residence_application(218)
        m.put("residence_application.ck_residence_application_document_type",List.of("document_type","mail","bill_capture"));
        m.put("residence_application.ck_residence_application_status",List.of("status","submitted","in_review","supplement_requested","approved","rejected","expired","revoked","canceled"));
        m.put("residence_application.ck_residence_application_round",List.of("round >= 1"));
        m.put("residence_application.ck_residence_application_supplement",List.of("supplement_requested","supplement_due_at is not null"));
        m.put("residence_application.ck_residence_application_decided",List.of("approved","rejected","expired","revoked","decided_at is not null"));
        m.put("residence_application.ck_residence_application_approved",List.of("approved_at is null","valid_until > approved_at","name_matched is true","address_matched is true","recent_issued is true","issuer_verified is true"));
        m.put("residence_application.ck_residence_application_badge",List.of("approved","expired","revoked","approved_at is not null"));
        m.put("residence_application.ck_residence_application_ended",List.of("expired","revoked","ended_at is not null","end_reason is not null"));
        m.put("residence_application.ck_residence_application_end_reason",List.of("end_reason is null","expired","moved_out","replaced","admin_revoked"));
        m.put("residence_application.ck_residence_application_reason",List.of("reason_code is null","unreadable","identity_reverify","family_name","reuse_suspected","other"));
        m.put("residence_application_evidence.ck_residence_application_evidence_round",List.of("round >= 1"));
        m.put("residence_application_event.ck_residence_application_event_action",List.of("action","submitted","resubmitted","review_started","canceled","expired"));
        m.put("business_account.ck_business_account_type",List.of("business_type","developer_advertiser","moving_partner","interior_partner","real_estate_broker"));
        m.put("business_account.ck_business_status",List.of("status","draft","pending_review","active","suspended","expired"));
        m.put("business_account.ck_business_creator_identity",List.of("created_by_admin_id","created_by_member_id","<>"));
        m.put("business_account.ck_business_managed_profile",List.of("business_name","request_fingerprint","contact_name","contact_phone","updated_by_admin_id","updated_by_member_id"));
        m.put("business_account.ck_business_deleted_actor",List.of("deleted_at","deleted_by_admin_id","deleted_by_member_id","<>"));
        m.put("business_application.ck_business_application_version",List.of("version","> 0"));
        m.put("business_application.ck_business_application_status",List.of("status","draft"));
        m.put("business_audit_log.ck_business_audit_action",List.of("action","create_draft","create_business","update_business","change_business_status","delete_business"));
        m.put("business_audit_log.ck_business_audit_statuses",List.of("from_status","to_status","draft","pending_review","active","suspended","expired"));
        m.put("business_audit_log.ck_business_audit_lifecycle",List.of("action","business_version","from_status","to_status","reason","btrim","500"));
        m.put("business_audit_log.ck_business_audit_identity",List.of("actor_admin_id","actor_member_id","<>"));
        m.put("field_record_transcript_segment.ck_field_record_transcript_segment_range",List.of("seq >= 0","start_ms >= 0","end_ms >= start_ms"));
        var campaignStates=List.of("draft","pending_review","approved","suspended","expired");
        m.put("presale_campaign.ck_campaign_version",List.of("row_version >= 0","current_revision > 0"));
        m.put("presale_campaign.ck_campaign_approval",List.of("approved_revision","current_revision",">= 1","<="));
        m.put("presale_campaign.ck_campaign_approved_current",List.of("status","approved","approved_revision = current_revision","is not null"));
        m.put("presale_campaign.ck_campaign_status",withColumn("status",campaignStates));
        m.put("presale_campaign.ck_campaign_delete_actor",List.of("deleted_at","deleted_by_admin_id","deleted_by_member_id","<>"));
        m.put("presale_campaign.ck_campaign_creator_identity",List.of("created_by_admin_id","created_by_member_id","<>"));
        m.put("presale_campaign.ck_campaign_updater_identity",List.of("updated_by_admin_id","updated_by_member_id","is not null"));
        m.put("presale_campaign_revision.presale_campaign_revision_revision_check",List.of("revision > 0"));
        m.put("presale_campaign_revision.presale_campaign_revision_details_check",List.of("jsonb_typeof","details","object"));
        m.put("presale_campaign_revision.ck_campaign_revision_identity",List.of("created_by_admin_id","created_by_member_id","<>"));
        m.put("presale_campaign_audit.presale_campaign_audit_revision_check",List.of("revision > 0"));
        m.put("presale_campaign_audit.presale_campaign_audit_campaign_version_check",List.of("campaign_version >= 0"));
        m.put("presale_campaign_audit.presale_campaign_audit_action_check",List.of("action","create_campaign","update_campaign","change_status","review_campaign","delete_campaign"));
        m.put("presale_campaign_audit.presale_campaign_audit_from_status_check",withColumn("from_status",campaignStates));
        m.put("presale_campaign_audit.presale_campaign_audit_to_status_check",withColumn("to_status",campaignStates));
        m.put("presale_campaign_audit.presale_campaign_audit_reason_check",List.of("length","btrim","reason","> 0"));
        m.put("presale_campaign_audit.ck_campaign_review_evidence",List.of("action","review_campaign","review_details is not null"));
        m.put("presale_campaign_audit.ck_campaign_audit_identity",List.of("actor_admin_id","actor_member_id","<>"));
        var brokerStates=List.of("draft","pending_review","verified","needs_correction","rejected","suspended","expired");
        var partnerStates=List.of("draft","pending_review","active","needs_correction","rejected","suspended","expired");
        var listingStates=List.of("draft","pending_review","active","needs_correction","rejected","suspended");
        dataChecks(m,"broker_office","details",brokerStates);
        dataChecks(m,"partner_profile","content",partnerStates);
        dataChecks(m,"property_listing","content",listingStates);
        m.put("broker_office.broker_office_verification_check",List.of("verification is null","jsonb_typeof","object"));
        m.put("broker_office.broker_office_confirmed_business_version_check",List.of("confirmed_business_version >= 0"));
        m.put("broker_office.ck_broker_verification_pair",List.of("verification is null","confirmed_business_version is null","="));
        m.put("broker_office.ck_broker_verified",List.of("status","verified","verification is not null","confirmed_business_version is not null"));
        m.put("broker_office.ck_broker_deleted",List.of("deleted_at is null","deleted_by_admin_id is null","="));
        auditChecks(m,"broker_office_audit","office_version","details",brokerStates,"ck_broker_audit_review");
        m.put("partner_profile.partner_profile_service_type_check",List.of("service_type","moving_partner","interior_partner"));
        m.put("partner_profile.partner_profile_approved_business_version_check",List.of("approved_business_version >= 0"));
        m.put("partner_profile.ck_partner_approval_pair",List.of("approved_at is null","approved_business_version is null","="));
        m.put("partner_profile.ck_partner_active",List.of("status","active","approved_at is not null","approved_business_version is not null"));
        m.put("partner_profile.ck_partner_deleted",List.of("deleted_at is null","deleted_by_admin_id is null","="));
        m.put("partner_profile_region.partner_profile_region_region_code_check",List.of("region_code","11","11110","11140","11170","11200","11215","11230","11260","11290","11305","11320","11350","11380","11410","11440","11470","11500","11530","11545","11560","11590","11620","11650","11680","11710","11740"));
        auditChecks(m,"partner_profile_audit","partner_version","details",partnerStates,"ck_partner_audit_review");
        m.put("property_listing.property_listing_source_reference_check",List.of("length","btrim","source_reference","> 0"));
        m.put("property_listing.property_listing_trade_type_check",List.of("trade_type","sale","jeonse","monthly_rent"));
        m.put("property_listing.property_listing_approval_check",List.of("approval is null","jsonb_typeof","object"));
        m.put("property_listing.ck_listing_active",List.of("status","active","approval is not null"));
        m.put("property_listing.ck_listing_deleted",List.of("deleted_at is null","deleted_by_admin_id is null","="));
        m.put("property_listing.ck_listing_lifecycle_object",List.of("jsonb_typeof","lifecycle","object"));
        auditChecks(m,"property_listing_audit","listing_version","snapshot",listingStates,"ck_listing_audit_review");
        m.put("property_listing_audit.property_listing_audit_details_revision_check",List.of("details_revision > 0"));
        m.putAll(bmPhotoCheckFragments());
        return Map.copyOf(m);
    }
    private static Map<String,List<String>> bmPhotoCheckFragments() {
        var m=new LinkedHashMap<String,List<String>>();
        m.put("bm_photo_collection.bm_photo_collection_current_revision_check",List.of("current_revision > 0"));
        m.put("bm_photo_collection.bm_photo_collection_row_version_check",List.of("row_version >= 0"));
        m.put("bm_photo_collection.ck_bm_photo_one_target",List.of("num_nonnulls","campaign_id","partner_id","listing_id","= 1"));
        m.put("bm_photo_collection.ck_bm_photo_managed",List.of("managed","current_revision is not null","="));
        m.put("bm_photo_asset.bm_photo_asset_state_check",List.of("state","pending","verifying","ready","failed","expired","cancelled"));
        m.put("bm_photo_asset.bm_photo_asset_content_type_check",List.of("content_type","image/jpeg","image/png"));
        m.put("bm_photo_asset.bm_photo_asset_size_bytes_check",List.of("size_bytes >= 1","size_bytes <= 10485760"));
        m.put("bm_photo_asset.bm_photo_asset_prepared_headers_check",List.of("prepared_headers is null","jsonb_typeof","object"));
        m.put("bm_photo_asset.bm_photo_asset_safe_content_type_check",List.of("safe_content_type","image/jpeg","image/png"));
        m.put("bm_photo_asset.bm_photo_asset_safe_size_bytes_check",List.of("safe_size_bytes >= 1","safe_size_bytes <= 10485760"));
        m.put("bm_photo_asset.bm_photo_asset_width_check",List.of("width > 0"));
        m.put("bm_photo_asset.bm_photo_asset_height_check",List.of("height > 0"));
        m.put("bm_photo_asset.bm_photo_asset_row_version_check",List.of("row_version >= 0"));
        m.put("bm_photo_asset.ck_bm_photo_ready",List.of("state","ready","safe_key is not null","safe_content_type is not null","safe_size_bytes is not null","sha256 is not null","length","64","width is not null","height is not null","24000000"));
        m.put("bm_photo_asset.ck_bm_photo_verify_lease",List.of("state","verifying","verification_token is not null","lease_until is not null","="));
        m.put("bm_photo_revision.bm_photo_revision_revision_check",List.of("revision > 0"));
        m.put("bm_photo_revision.bm_photo_revision_target_version_check",List.of("target_version >= 0"));
        m.put("bm_photo_revision.bm_photo_revision_details_revision_check",List.of("details_revision > 0"));
        m.put("bm_photo_revision.bm_photo_revision_reason_check",List.of("length","btrim","reason","> 0"));
        m.put("bm_photo_revision_item.bm_photo_revision_item_position_check",List.of("\"position\" >= 0","\"position\" <= 19"));
        m.put("bm_photo_operation.bm_photo_operation_kind_check",List.of("kind","prepare","complete","apply"));
        m.put("bm_photo_operation.bm_photo_operation_fingerprint_check",List.of("length","fingerprint","64"));
        m.put("bm_photo_operation.bm_photo_operation_state_check",List.of("state","pending","complete","failed"));
        m.put("bm_photo_operation.bm_photo_operation_result_check",List.of("result is null","jsonb_typeof","object"));
        m.put("bm_photo_cleanup_intent.bm_photo_cleanup_intent_content_type_check",List.of("content_type","image/jpeg","image/png"));
        m.put("bm_photo_cleanup_intent.bm_photo_cleanup_intent_size_bytes_check",List.of("size_bytes >= 1","size_bytes <= 10485760"));
        return Map.copyOf(m);
    }
    private static List<String> withColumn(String column,List<String> values) {
        return java.util.stream.Stream.concat(java.util.stream.Stream.of(column),values.stream()).toList();
    }
    private static void dataChecks(Map<String,List<String>> m,String table,String json,List<String> states) {
        m.put(table+"."+table+"_"+json+"_check",List.of("jsonb_typeof",json,"object"));
        m.put(table+"."+table+"_details_revision_check",List.of("details_revision > 0"));
        m.put(table+"."+table+"_status_check",withColumn("status",states));
        m.put(table+"."+table+"_row_version_check",List.of("row_version >= 0"));
        m.put(table+"."+table+"_request_fingerprint_check",List.of("length","request_fingerprint","64"));
    }
    private static void auditChecks(Map<String,List<String>> m,String table,String version,String json,List<String> states,String reviewCheck) {
        m.put(table+"."+table+"_"+version+"_check",List.of(version+" >= 0"));
        m.put(table+"."+table+"_action_check",List.of("action","create","update","status","review","delete"));
        m.put(table+"."+table+"_from_status_check",withColumn("from_status",states));
        m.put(table+"."+table+"_to_status_check",withColumn("to_status",states));
        m.put(table+"."+table+"_"+json+"_check",List.of("jsonb_typeof",json,"object"));
        m.put(table+"."+table+"_review_check",List.of("review is null","jsonb_typeof","object"));
        m.put(table+"."+table+"_reason_check",List.of("length","btrim","reason","> 0"));
        m.put(table+"."+reviewCheck,List.of("action","review","review is not null","="));
    }

    private static final Map<String, IndexExpectation> EXPECTED_INDEX_DEFINITIONS = Map.ofEntries(
            Map.entry("idx_apartment_district", index("apartment", false, "btree", List.of("district_code", "district_name"), List.of())),
            Map.entry("idx_apartment_dong", index("apartment", false, "btree", List.of("district_code", "dong_name"), List.of())),
            Map.entry("idx_apartment_coord", index("apartment", false, "btree", List.of("latitude", "longitude"), List.of())),
            Map.entry("idx_apartment_name_trgm", index("apartment", false, "gin", List.of("name", "gin_trgm_ops"), List.of())),
            Map.entry("idx_apartment_address_trgm", index("apartment", false, "gin", List.of("address", "gin_trgm_ops"), List.of())),
            Map.entry("idx_apartment_dong_trgm", index("apartment", false, "gin", List.of("dong_name", "gin_trgm_ops"), List.of())),
            Map.entry("idx_apartment_location_gist", index("apartment", false, "gist", List.of("st_setsrid", "st_makepoint", "longitude", "latitude", "geography"), List.of())),
            Map.entry("idx_transaction_recent", index("apartment_transaction", false, "btree", List.of("apartment_id", "deal_date desc"), List.of())),
            Map.entry("idx_apartment_favorite_member", index("apartment_favorite", false, "btree", List.of("member_id", "id desc"), List.of())),
            Map.entry("idx_study_apartment_status", index("study", false, "btree", List.of("apartment_id", "status", "id desc"), List.of())),
            Map.entry("idx_study_member_member_status", index("study_member", false, "btree", List.of("member_id", "status", "study_id"), List.of())),
            Map.entry("idx_schedule_start", index("schedule", false, "btree", List.of("start_at", "status"), List.of())),
            Map.entry("idx_file_meta_expiry", index("file_meta", false, "btree", List.of("expires_at"), List.of("deleted_at is null", "expires_at is not null"))),
            Map.entry("idx_chat_message_study", index("chat_message", false, "btree", List.of("study_id", "id desc"), List.of())),
            Map.entry("idx_notification_recipient", index("notification", false, "btree", List.of("recipient_id", "id desc"), List.of())),
            Map.entry("idx_notification_target", index("notification", false, "btree", List.of("category", "target_screen", "target_id", "target_sub_id"), List.of())),
            Map.entry("idx_field_participant_member", index("field_participant", false, "btree", List.of("member_id", "session_id"), List.of())),
            Map.entry("idx_field_record_author", index("field_record", false, "btree", List.of("author_id", "created_at desc"), List.of("deleted_at is null"))),
            Map.entry("idx_field_record_item", index("field_record", false, "btree", List.of("checklist_item_id", "created_at"), List.of("deleted_at is null"))),
            Map.entry("idx_report_apartment_status", index("report", false, "btree", List.of("apartment_id", "status", "completed_at desc"), List.of())),
            Map.entry("idx_report_favorite_member", index("report_favorite", false, "btree", List.of("member_id", "id desc"), List.of())),
            Map.entry("idx_report_evidence_report", index("report_evidence", false, "btree", List.of("report_id", "display_order", "id"), List.of())),
            Map.entry("idx_post_board_recent", index("post", false, "btree", List.of("board_type", "status", "created_at desc"), List.of("deleted_at is null"))),
            Map.entry("idx_post_hot_candidates", index("post", false, "btree", List.of("board_type", "status", "view_count desc", "created_at desc"), List.of("deleted_at is null"))),
            Map.entry("idx_post_author", index("post", false, "btree", List.of("author_id", "id desc"), List.of())),
            Map.entry("uq_post_auto_report_per_report", index("post", true, "btree", List.of("report_id"), List.of("is_auto_report", "report_id is not null"))),
            Map.entry("idx_post_comment_post", index("post_comment", false, "btree", List.of("post_id", "id"), List.of())),
            Map.entry("idx_post_comment_author", index("post_comment", false, "btree", List.of("author_id", "id desc"), List.of())),
            Map.entry("idx_post_like_post", index("post_like", false, "btree", List.of("post_id", "id"), List.of())),
            Map.entry("idx_post_attachment_post", index("post_attachment", false, "btree", List.of("post_id", "display_order"), List.of())),
            Map.entry("idx_post_search_trgm", index("post", false, "gin", List.of("title", "coalesce", "content", "gin_trgm_ops"), List.of())),
            Map.entry("idx_follow_follower", index("follow", false, "btree", List.of("follower_id", "id desc"), List.of())),
            Map.entry("idx_chatbot_conversation_member", index("chatbot_conversation", false, "btree", List.of("member_id", "last_message_at desc"), List.of())),
            Map.entry("idx_chatbot_message_conv", index("chatbot_message", false, "btree", List.of("conversation_id", "id"), List.of())),
            Map.entry("idx_chatbot_message_processing", index("chatbot_message", false, "btree", List.of("status", "created_at"), List.of("status", "pending", "processing"))),
            Map.entry("uq_chat_message_sender_client_message", index("chat_message", true, "btree", List.of("sender_id", "client_message_id"), List.of("sender_id is not null", "client_message_id is not null"))),
            Map.entry("idx_stt_job_member_status", index("stt_job", false, "btree", List.of("member_id", "status"), List.of())),
            Map.entry("idx_stt_job_study_status", index("stt_job", false, "btree", List.of("study_id", "status"), List.of())),
            Map.entry("idx_stt_job_attempt_job", index("stt_job_attempt", false, "btree", List.of("stt_job_id", "attempt_no"), List.of())),
            Map.entry("uq_post_attachment_file", index("post_attachment", true, "btree", List.of("file_id"), List.of())),
            Map.entry("idx_study_notice_active_study_id_id", index("study_notice", false, "btree", List.of("study_id", "id desc"), List.of("deleted_at is null"))),
            Map.entry("idx_field_visit_start_request_session", index("field_visit_start_request", false, "btree", List.of("session_id"), List.of())),
            Map.entry("idx_post_comment_post_created_active", index("post_comment", false, "btree", List.of("post_id", "created_at", "id"), List.of("deleted_at is null"))),
            Map.entry("idx_stt_dispatch_outbox_ready", index("stt_dispatch_outbox", false, "btree", List.of("status", "next_attempt_at", "id"), List.of())),
            Map.entry("idx_stt_audio_cleanup_ready", index("stt_audio_cleanup_job", false, "btree", List.of("status", "next_attempt_at", "id"), List.of())),
            Map.entry("idx_route_waypoint_item_checklist_item", index("field_visit_route_waypoint_item", false, "btree", List.of("checklist_item_id"), List.of())),
            Map.entry("idx_field_visit_close_vote_session_id", index("field_visit_close_vote", false, "btree", List.of("field_session_id"), List.of())),
            Map.entry("idx_notification_recipient_read_sent", index("notification", false, "btree", List.of("recipient_id", "is_read", "sent_at desc", "id desc"), List.of())),
            Map.entry("idx_member_review_reviewee_created", index("member_review", false, "btree", List.of("reviewee_id", "created_at desc", "id desc"), List.of())),
            Map.entry("uq_apartment_match_rule_active_apt_seq_dong", index("apartment_match_rule", true, "btree", List.of("apt_seq", "apt_dong"), List.of("deleted_at is null"))),
            Map.entry("idx_apartment_district_source", index("apartment", false, "btree", List.of("district_code", "source"), List.of())),
            Map.entry("uq_apartment_kapt_alias_primary", index("apartment_kapt_alias", true, "btree", List.of("apartment_id"), List.of("role", "primary"))),
            Map.entry("idx_apartment_kapt_alias_apartment", index("apartment_kapt_alias", false, "btree", List.of("apartment_id"), List.of())),
            Map.entry("idx_apartment_merge_history_representative", index("apartment_merge_history", false, "btree", List.of("representative_apartment_id", "merged_at desc"), List.of())),
            Map.entry("idx_transaction_source_record_dedup_key", index("transaction_source_record", false, "btree", List.of("dedup_key"), List.of())),
            Map.entry("idx_transaction_source_record_gap_key", index("transaction_source_record", false, "btree", List.of("gap_key"), List.of())),
            Map.entry("idx_transaction_source_record_lawd_deal_ym", index("transaction_source_record", false, "btree", List.of("lawd_code", "deal_ym"), List.of())),
            Map.entry("uq_ingest_exclusion_rule_active_transaction", index("ingest_exclusion_rule", true, "btree", List.of("gap_key"), List.of("scope", "transaction", "deleted_at is null"))),
            Map.entry("uq_ingest_exclusion_rule_active_complex", index("ingest_exclusion_rule", true, "btree", List.of("apt_seq", "apt_dong"), List.of("scope", "complex", "deleted_at is null"))),
            Map.entry("idx_ingest_gap_exclusion_rule", index("ingest_gap", false, "btree", List.of("exclusion_rule_id"), List.of("exclusion_rule_id is not null"))),
            Map.entry("idx_transaction_relink_history_apt_seq", index("transaction_relink_history", false, "btree", List.of("apt_seq", "id desc"), List.of())),
            Map.entry("idx_transaction_relink_history_status", index("transaction_relink_history", false, "btree", List.of("status", "id desc"), List.of())),
            Map.entry("idx_transaction_relink_item_history", index("transaction_relink_item", false, "btree", List.of("history_id", "id"), List.of())),
            Map.entry("idx_transaction_relink_item_dedup_key", index("transaction_relink_item", false, "btree", List.of("dedup_key"), List.of())),
            Map.entry("idx_transaction_source_record_apt_seq", index("transaction_source_record", false, "btree", List.of("payload ->> 'aptseq'", "id"), List.of())),
            Map.entry("idx_apartment_transfer_history_manual", index("apartment_transfer_history", false, "btree", List.of("manual_apartment_id"), List.of())),
            Map.entry("idx_apartment_transfer_history_target", index("apartment_transfer_history", false, "btree", List.of("target_apartment_id", "transferred_at desc"), List.of())),
            Map.entry("uq_member_withdrawal_member_pending", index("member_withdrawal", true, "btree", List.of("member_id"), List.of("status", "pending"))),
            Map.entry("idx_member_withdrawal_status_purge_scheduled_at", index("member_withdrawal", false, "btree", List.of("status", "purge_scheduled_at"), List.of())),
            Map.entry("idx_social_account_member_id", index("social_account", false, "btree", List.of("member_id"), List.of())),
            Map.entry("idx_follow_following_id", index("follow", false, "btree", List.of("following_id"), List.of())),
            Map.entry("idx_member_block_blocked_id", index("member_block", false, "btree", List.of("blocked_id"), List.of())),
            Map.entry("idx_file_derivative_source_file_id", index("file_derivative", false, "btree", List.of("source_file_id"), List.of())),
            Map.entry("idx_ai_execution_run_feature_requested", index("ai_execution_run", false, "btree", List.of("feature_type", "requested_at desc"), List.of())),
            Map.entry("idx_ai_execution_run_status_requested", index("ai_execution_run", false, "btree", List.of("status", "requested_at desc"), List.of())),
            Map.entry("idx_ai_execution_run_report", index("ai_execution_run", false, "btree", List.of("report_id"), List.of())),
            Map.entry("idx_ai_execution_run_session_member", index("ai_execution_run", false, "btree", List.of("field_session_id", "member_id"), List.of())),
            Map.entry("idx_ai_execution_event_run_occurred", index("ai_execution_event", false, "btree", List.of("run_id", "occurred_at", "id"), List.of())),
            Map.entry("uq_ai_execution_open_report", index("ai_execution_run", true, "btree", List.of("report_id"), List.of("feature_type", "report", "status", "pending", "in_progress"))),
            Map.entry("idx_apartment_review_pending_member_status", index("apartment_review_pending", false, "btree", List.of("member_id", "status", "created_at desc"), List.of())),
            Map.entry("idx_photo_job_status_dispatched", index("photo_job", false, "btree", List.of("status", "last_dispatched_at"), List.of())),
            Map.entry("idx_photo_job_status_updated", index("photo_job", false, "btree", List.of("status", "updated_at"), List.of())),
            Map.entry("idx_photo_job_outbox_ready", index("photo_job_outbox", false, "btree", List.of("status", "next_attempt_at", "id"), List.of())),
            Map.entry("idx_file_derivative_claimable", index("file_derivative", false, "btree", List.of("derivative_kind", "status", "lease_expires_at", "id"), List.of())),
            // V48 admin_account(211)
            Map.entry("idx_admin_audit_log_admin_account_created", index("admin_audit_log", false, "btree", List.of("admin_account_id", "created_at"), List.of())),
            // V57 content_report(102)
            Map.entry("idx_content_report_target", index("content_report", false, "btree", List.of("target_type", "target_id"), List.of())),
            // V78 apartment_review(214)
            Map.entry("uq_apartment_review_member_apartment_live", index("apartment_review", true, "btree", List.of("member_id", "apartment_id"), List.of("status", "deleted"))),
            Map.entry("idx_apartment_review_apartment_published", index("apartment_review", false, "btree", List.of("apartment_id", "id desc"), List.of("status", "published"))),
            // V79 report_publication(34)
            Map.entry("uq_report_publication_report_live", index("report_publication", true, "btree", List.of("report_id"), List.of("status", "published"))),
            // V88 residence_evidence(221)
            Map.entry("idx_residence_evidence_file_destroy_due", index("residence_evidence_file", false, "btree", List.of("destroy_after"), List.of("destroyed_at is null"))),
            Map.entry("idx_residence_evidence_file_member", index("residence_evidence_file", false, "btree", List.of("member_id"), List.of())),
            Map.entry("idx_residence_evidence_access_log_file", index("residence_evidence_access_log", false, "btree", List.of("evidence_file_id", "created_at"), List.of())),
            Map.entry("idx_residence_evidence_access_log_admin", index("residence_evidence_access_log", false, "btree", List.of("admin_account_id", "created_at"), List.of())),
            Map.entry("idx_residence_evidence_access_log_created", index("residence_evidence_access_log", false, "btree", List.of("created_at"), List.of())),
            Map.entry("idx_apartment_visit_certification_override_member_apartment", index("apartment_visit_certification_override", false, "btree", List.of("member_id", "apartment_id", "created_at", "id"), List.of())),
            Map.entry("idx_apartment_visit_certification_access_log_member", index("apartment_visit_certification_access_log", false, "btree", List.of("member_id", "created_at"), List.of())),
            Map.entry("idx_apartment_visit_certification_access_log_admin", index("apartment_visit_certification_access_log", false, "btree", List.of("admin_account_id", "created_at"), List.of())),
            // V103 location ledger(127)
            Map.entry("idx_location_consent_event_member", index("location_consent_event", false, "btree", List.of("member_id", "id desc"), List.of())),
            Map.entry("idx_location_usage_ledger_member", index("location_usage_ledger", false, "btree", List.of("member_id", "occurred_at desc", "id desc"), List.of())),
            Map.entry("idx_location_usage_ledger_occurred", index("location_usage_ledger", false, "btree", List.of("occurred_at"), List.of())),
            Map.entry("idx_location_ledger_view_audit_member", index("location_ledger_view_audit", false, "btree", List.of("target_member_id", "created_at"), List.of())),
            Map.entry("idx_location_ledger_view_audit_admin", index("location_ledger_view_audit", false, "btree", List.of("admin_account_id", "created_at"), List.of())),
            Map.entry("idx_location_ledger_view_audit_created", index("location_ledger_view_audit", false, "btree", List.of("created_at"), List.of())),
            Map.entry("idx_moderation_decision_target", index("moderation_decision", false, "btree", List.of("target_type", "target_id", "created_at"), List.of())),
            Map.entry("idx_member_sanction_member", index("member_sanction", false, "btree", List.of("member_id", "starts_at"), List.of())),
            Map.entry("uq_residence_application_open_member", index("residence_application", true, "btree", List.of("member_id"), List.of("submitted", "in_review", "supplement_requested"))),
            Map.entry("uq_residence_application_approved_member", index("residence_application", true, "btree", List.of("member_id"), List.of("status", "approved"))),
            Map.entry("idx_residence_application_apartment_member", index("residence_application", false, "btree", List.of("apartment_id", "member_id"), List.of("approved_at is not null"))),
            Map.entry("idx_bm_inquiry_partner_history", index("bm_inquiry_action", false, "btree", List.of("inquiry_id", "id desc"), List.of("partner_subject is not null")))
    );

    private static final List<String> EXPECTED_HOT_VIEW_FRAGMENTS = List.of(
            "from post_like",
            "from post_comment",
            "deleted_at is null",
            "view_count",
            "like_count",
            "comment_count",
            "greatest",
            "168",
            "3600",
            "0.1",
            "status",
            "active",
            "7 days",
            ">=",
            "20",
            "dense_rank",
            "partition by",
            "board_type",
            "order by",
            "hot_score",
            "created_at",
            "post_id",
            "desc"
    );

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static JdbcTemplate jdbcTemplate;

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
        dataSource.setDriverClassName("org.postgresql.Driver");
        jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @AfterEach
    void cleanupFixture() {
        jdbcTemplate.update("DELETE FROM member WHERE email LIKE 'be033-constraint-%'");
    }

    @Test
    void 현재_운영_스키마의_FK_UNIQUE_CHECK_정의가_확정_매니페스트와_일치한다() {
        var expectedCheckFragments=new LinkedHashMap<>(EXPECTED_CHECK_FRAGMENTS);
        expectedCheckFragments.putAll(laterCheckFragments());
        var expectedChecks=new java.util.HashSet<>(EXPECTED_CHECKS);
        expectedChecks.addAll(laterCheckFragments().keySet());
        org.assertj.core.api.SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(loadForeignKeys()).as("foreign keys")
                    .containsExactlyInAnyOrderElementsOf(EXPECTED_FOREIGN_KEYS);
            soft.assertThat(loadCascadeForeignKeys()).as("cascade foreign keys")
                    .containsExactlyInAnyOrderElementsOf(EXPECTED_CASCADE_FOREIGN_KEYS);
            soft.assertThat(loadUniqueConstraints()).as("unique constraints")
                    .containsExactlyInAnyOrderElementsOf(EXPECTED_UNIQUES);
            soft.assertThat(loadCheckConstraints()).as("check constraints")
                    .containsExactlyInAnyOrderElementsOf(expectedChecks);
        });
        // Only the collection/current-revision cycle may defer validation until commit.
        assertThat(loadDeferrableConstraintCount()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT condeferrable AND condeferred
                FROM pg_constraint
                WHERE conrelid='public.bm_photo_collection'::regclass
                  AND conname='fk_bm_photo_current_revision' AND contype='f'
                """, Boolean.class)).isTrue();

        Map<String, String> checkDefinitions = loadCheckDefinitions();
        assertThat(expectedCheckFragments.keySet())
                .containsExactlyInAnyOrderElementsOf(expectedChecks);
        expectedCheckFragments.forEach((constraint, fragments) -> {
            String actual = checkDefinitions.get(constraint);
            assertThat(actual)
                    .as("CHECK definition for %s", constraint)
                    .isNotNull();
            assertContainsFragments(actual, fragments, "CHECK " + constraint);
        });
    }

    @Test
    void 현재_운영_스키마의_명시적_인덱스_정의와_HOT_VIEW를_검증한다() {
        Map<String, IndexMetadata> indexes = loadIndexMetadata();
        assertThat(EXPECTED_INDEX_DEFINITIONS.keySet())
                .containsExactlyInAnyOrderElementsOf(EXPECTED_INDEXES);
        EXPECTED_INDEX_DEFINITIONS.forEach((name, expected) -> {
            IndexMetadata actual = indexes.get(name);
            assertThat(actual).as("index metadata for %s", name).isNotNull();
            assertThat(actual.table()).as("index table for %s", name)
                    .isEqualTo(expected.table());
            assertThat(actual.unique()).as("index uniqueness for %s", name)
                    .isEqualTo(expected.unique());
            assertThat(actual.method()).as("index method for %s", name)
                    .isEqualTo(expected.method());
            assertOrderedFragments(
                    actual.keyDefinition(),
                    expected.keyFragments(),
                    "index keys " + name
            );
            if (expected.predicateFragments().isEmpty()) {
                assertThat(actual.predicate())
                        .as("index predicate for %s", name)
                        .isBlank();
            } else {
                assertContainsFragments(
                        actual.predicate(),
                        expected.predicateFragments(),
                        "index predicate " + name
                );
            }
        });

        List<String> viewColumns = jdbcTemplate.queryForList("""
                SELECT column_name
                FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'post_hot_metric'
                ORDER BY ordinal_position
                """, String.class);
        assertThat(viewColumns).containsExactly(
                "post_id", "board_type", "view_count", "like_count",
                "comment_count", "hot_score", "is_hot", "hot_rank", "created_at"
        );
        String viewDefinition = jdbcTemplate.queryForObject("""
                SELECT definition FROM pg_views
                WHERE schemaname = 'public' AND viewname = 'post_hot_metric'
                """, String.class);
        assertContainsFragments(
                viewDefinition,
                EXPECTED_HOT_VIEW_FRAGMENTS,
                "post_hot_metric view"
        );
    }

    @Test
    void 대표_FK_UNIQUE_CHECK_위반_DML은_PostgreSQL이_거부한다() {
        assertConstraintViolation(() -> jdbcTemplate.update("""
                INSERT INTO member_preference (member_id) VALUES (9223372036854770000)
                """), "23503", "member_preference_member_id_fkey");

        jdbcTemplate.update("""
                INSERT INTO member (
                    email, nickname, age_group_public_agreed,
                    service_notification_agreed, ad_notification_agreed
                ) VALUES ('be033-constraint-unique@test.local',
                          'be033-constraint-a', false, true, false)
                """);
        assertConstraintViolation(() -> jdbcTemplate.update("""
                INSERT INTO member (
                    email, nickname, age_group_public_agreed,
                    service_notification_agreed, ad_notification_agreed
                ) VALUES ('be033-constraint-unique@test.local',
                          'be033-constraint-b', false, true, false)
                """), "23505", "member_email_key");

        Long memberId = jdbcTemplate.queryForObject(
                "SELECT id FROM member WHERE email = 'be033-constraint-unique@test.local'",
                Long.class
        );
        assertConstraintViolation(() -> jdbcTemplate.update("""
                INSERT INTO follow (follower_id, following_id) VALUES (?, ?)
                """, memberId, memberId), "23514", "follow_check");
    }

    @Test
    void V43_제외_규칙_대상_CHECK와_살아_있는_규칙_부분_UNIQUE_원문_해시_UNIQUE를_PostgreSQL이_지킨다() {
        try {
            // TRANSACTION 범위에 aptSeq를 같이 넣으면 대상 CHECK 위반
            assertConstraintViolation(() -> jdbcTemplate.update("""
                    INSERT INTO ingest_exclusion_rule (scope, gap_key, apt_seq, apt_dong, reason, created_by)
                    VALUES ('TRANSACTION', 'T207C|2026-09-15|84.96|12|101', 'T207C', '', '사유', 'ADMIN:0')
                    """), "23514", "ck_ingest_exclusion_rule_target");
            // 처리자 형식
            assertConstraintViolation(() -> jdbcTemplate.update("""
                    INSERT INTO ingest_exclusion_rule (scope, apt_seq, apt_dong, reason, created_by)
                    VALUES ('COMPLEX', 'T207C', '', '사유', 'admin')
                    """), "23514", "ck_ingest_exclusion_rule_actor");
            // 살아 있는 같은 단지 규칙 2개 금지, 지운 규칙은 여러 개 허용
            jdbcTemplate.update("""
                    INSERT INTO ingest_exclusion_rule (scope, apt_seq, apt_dong, reason, created_by, deleted_at, deleted_by)
                    VALUES ('COMPLEX', 'T207C', '', '지운 규칙', 'ADMIN:0', now(), 'ADMIN:0')
                    """);
            jdbcTemplate.update("""
                    INSERT INTO ingest_exclusion_rule (scope, apt_seq, apt_dong, reason, created_by)
                    VALUES ('COMPLEX', 'T207C', '', '살아 있는 규칙', 'ADMIN:0')
                    """);
            assertConstraintViolation(() -> jdbcTemplate.update("""
                    INSERT INTO ingest_exclusion_rule (scope, apt_seq, apt_dong, reason, created_by)
                    VALUES ('COMPLEX', 'T207C', '', '중복', 'ADMIN:0')
                    """), "23505", "uq_ingest_exclusion_rule_active_complex");
            // 원문 해시 형식·중복
            assertConstraintViolation(() -> jdbcTemplate.update("""
                    INSERT INTO transaction_source_record (
                        content_hash, gap_key, lawd_code, deal_ym, payload, first_seen_run_key, last_seen_run_key
                    ) VALUES ('NOT-A-HASH', 'k', '11680', '202609', '{}'::jsonb, '20261023_001', '20261023_001')
                    """), "23514", "ck_transaction_source_record_content_hash");
            String hash = "0".repeat(64);
            jdbcTemplate.update("""
                    INSERT INTO transaction_source_record (
                        content_hash, gap_key, lawd_code, deal_ym, payload, first_seen_run_key, last_seen_run_key
                    ) VALUES (?, 'k', '11680', '202609', '{}'::jsonb, '20261023_001', '20261023_001')
                    """, hash);
            assertConstraintViolation(() -> jdbcTemplate.update("""
                    INSERT INTO transaction_source_record (
                        content_hash, gap_key, lawd_code, deal_ym, payload, first_seen_run_key, last_seen_run_key
                    ) VALUES (?, 'k2', '11680', '202609', '{}'::jsonb, '20261023_001', '20261023_001')
                    """, hash), "23505", "uk_transaction_source_record_content_hash");
        } finally {
            jdbcTemplate.update("DELETE FROM ingest_exclusion_rule WHERE apt_seq = 'T207C'");
            jdbcTemplate.update("DELETE FROM transaction_source_record WHERE gap_key IN ('k', 'k2')");
        }
    }

    @Test
    void V44_재연결_이력_완료_조건과_항목_결과_검수_연결_UNIQUE를_PostgreSQL이_지킨다() {
        try {
            // 규칙 작업은 규칙 변경·거래 갱신·결손 복구를 마치지 않으면 SUCCEEDED가 될 수 없다
            assertConstraintViolation(() -> jdbcTemplate.update("""
                    INSERT INTO transaction_relink_history (
                        operation, apt_seq, apt_dong, scope, target, reason, status, requested_by, finished_at,
                        rule_changed, transactions_done, recovery_done
                    ) VALUES ('RULE_APPLY', 'T226C', '', '{}'::jsonb, '{}'::jsonb, '사유', 'SUCCEEDED', 'ADMIN:0', now(),
                              TRUE, FALSE, TRUE)
                    """), "23514", "ck_transaction_relink_history_succeeded");
            // RUNNING이면 종료 시각이 없어야 한다
            assertConstraintViolation(() -> jdbcTemplate.update("""
                    INSERT INTO transaction_relink_history (operation, apt_seq, apt_dong, scope, target, reason, status,
                                                            requested_by, finished_at)
                    VALUES ('REMATCH', 'T226C', '', '{}'::jsonb, '{}'::jsonb, '사유', 'RUNNING', 'ADMIN:0', now())
                    """), "23514", "ck_transaction_relink_history_finished");
            // 전환은 aptSeq 범위가 없다
            assertConstraintViolation(() -> jdbcTemplate.update("""
                    INSERT INTO transaction_relink_history (operation, apt_seq, apt_dong, scope, target, reason, status,
                                                            requested_by)
                    VALUES ('NAME_PARTIAL_CONVERSION', 'T226C', '', '{}'::jsonb, '{}'::jsonb, '사유', 'RUNNING', 'ADMIN:0')
                    """), "23514", "ck_transaction_relink_history_scope");
            Long historyId = jdbcTemplate.queryForObject("""
                    INSERT INTO transaction_relink_history (operation, apt_seq, apt_dong, scope, target, reason, status,
                                                            requested_by)
                    VALUES ('REMATCH', 'T226C', '', '{}'::jsonb, '{}'::jsonb, '사유', 'RUNNING', 'ADMIN:0')
                    RETURNING id
                    """, Long.class);
            // DETACHED면 변경 후 아파트가 없고 결손 사유가 있어야 한다
            assertConstraintViolation(() -> jdbcTemplate.update("""
                    INSERT INTO transaction_relink_item (history_id, dedup_key, before_apartment_id, after_apartment_id, result)
                    VALUES (?, 'k', 1, 2, 'DETACHED')
                    """, historyId), "23514", "ck_transaction_relink_item_detached");
            assertConstraintViolation(() -> jdbcTemplate.update("""
                    INSERT INTO transaction_relink_item (history_id, dedup_key, after_apartment_id, result)
                    VALUES (9223372036854770000, 'k', 1, 'UNCHANGED')
                    """), "23503", "fk_transaction_relink_item_history");
            // 검수는 연결당 1행
            jdbcTemplate.update("""
                    INSERT INTO transaction_link_review (apt_seq, apt_dong, apartment_id, status, reviewed_by)
                    VALUES ('T226C', '', 1, 'CONFIRMED', 'ADMIN:0')
                    """);
            assertConstraintViolation(() -> jdbcTemplate.update("""
                    INSERT INTO transaction_link_review (apt_seq, apt_dong, apartment_id, status, reviewed_by)
                    VALUES ('T226C', '', 1, 'ON_HOLD', 'ADMIN:0')
                    """), "23505", "uk_transaction_link_review_link");
            assertConstraintViolation(() -> jdbcTemplate.update("""
                    INSERT INTO transaction_link_review (apt_seq, apt_dong, apartment_id, status, reviewed_by)
                    VALUES ('T226C', '101', 1, 'STALE', 'ADMIN:0')
                    """), "23514", "ck_transaction_link_review_status");
        } finally {
            jdbcTemplate.update("DELETE FROM transaction_relink_item WHERE dedup_key = 'k'");
            jdbcTemplate.update("DELETE FROM transaction_relink_history WHERE apt_seq = 'T226C'");
            jdbcTemplate.update("DELETE FROM transaction_link_review WHERE apt_seq = 'T226C'");
        }
    }

    private Set<String> loadForeignKeys() {
        return loadForeignKeys(false);
    }

    private Set<String> loadCascadeForeignKeys() {
        return loadForeignKeys(true);
    }

    private Set<String> loadForeignKeys(boolean cascadeOnly) {
        return Set.copyOf(jdbcTemplate.queryForList("""
                SELECT format(
                    '%s(%s)->%s(%s)',
                    source.relname,
                    string_agg(source_column.attname, ',' ORDER BY source_key.ordinality),
                    target.relname,
                    string_agg(target_column.attname, ',' ORDER BY source_key.ordinality)
                )
                FROM pg_constraint constraint_def
                JOIN pg_class source ON source.oid = constraint_def.conrelid
                JOIN pg_namespace namespace ON namespace.oid = source.relnamespace
                JOIN pg_class target ON target.oid = constraint_def.confrelid
                CROSS JOIN LATERAL unnest(constraint_def.conkey)
                    WITH ORDINALITY AS source_key(attnum, ordinality)
                JOIN LATERAL unnest(constraint_def.confkey)
                    WITH ORDINALITY AS target_key(attnum, ordinality)
                    ON target_key.ordinality = source_key.ordinality
                JOIN pg_attribute source_column
                    ON source_column.attrelid = source.oid
                    AND source_column.attnum = source_key.attnum
                JOIN pg_attribute target_column
                    ON target_column.attrelid = target.oid
                    AND target_column.attnum = target_key.attnum
                WHERE namespace.nspname = 'public'
                  AND constraint_def.contype = 'f'
                  AND (? = FALSE OR constraint_def.confdeltype = 'c')
                GROUP BY constraint_def.oid, source.relname, target.relname
                """, String.class, cascadeOnly));
    }

    private Set<String> loadUniqueConstraints() {
        return Set.copyOf(jdbcTemplate.queryForList("""
                SELECT format(
                    '%s(%s)',
                    relation.relname,
                    string_agg(column_def.attname, ',' ORDER BY key_def.ordinality)
                )
                FROM pg_constraint constraint_def
                JOIN pg_class relation ON relation.oid = constraint_def.conrelid
                JOIN pg_namespace namespace ON namespace.oid = relation.relnamespace
                CROSS JOIN LATERAL unnest(constraint_def.conkey)
                    WITH ORDINALITY AS key_def(attnum, ordinality)
                JOIN pg_attribute column_def
                    ON column_def.attrelid = relation.oid
                    AND column_def.attnum = key_def.attnum
                WHERE namespace.nspname = 'public' AND constraint_def.contype = 'u'
                GROUP BY constraint_def.oid, relation.relname
                """, String.class));
    }

    private Set<String> loadCheckConstraints() {
        return Set.copyOf(jdbcTemplate.queryForList("""
                SELECT relation.relname || '.' || constraint_def.conname
                FROM pg_constraint constraint_def
                JOIN pg_class relation ON relation.oid = constraint_def.conrelid
                JOIN pg_namespace namespace ON namespace.oid = relation.relnamespace
                WHERE namespace.nspname = 'public'
                  AND relation.relname <> 'spatial_ref_sys'
                  AND constraint_def.contype = 'c'
                """, String.class));
    }

    private int loadDeferrableConstraintCount() {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM pg_constraint constraint_def
                JOIN pg_class relation ON relation.oid = constraint_def.conrelid
                JOIN pg_namespace namespace ON namespace.oid = relation.relnamespace
                WHERE namespace.nspname = 'public'
                  AND constraint_def.contype IN ('f', 'u')
                  AND constraint_def.condeferrable
                """, Integer.class);
        return count == null ? 0 : count;
    }

    private Map<String, String> loadCheckDefinitions() {
        Map<String, String> definitions = new LinkedHashMap<>();
        jdbcTemplate.query("""
                SELECT relation.relname || '.' || constraint_def.conname AS constraint_name,
                       pg_get_constraintdef(constraint_def.oid, TRUE) AS definition
                FROM pg_constraint constraint_def
                JOIN pg_class relation ON relation.oid = constraint_def.conrelid
                JOIN pg_namespace namespace ON namespace.oid = relation.relnamespace
                WHERE namespace.nspname = 'public'
                  AND relation.relname <> 'spatial_ref_sys'
                  AND constraint_def.contype = 'c'
                """, (org.springframework.jdbc.core.RowCallbackHandler) resultSet -> definitions.put(
                resultSet.getString("constraint_name"),
                resultSet.getString("definition")
        ));
        return definitions;
    }

    private Map<String, IndexMetadata> loadIndexMetadata() {
        Map<String, IndexMetadata> indexes = new LinkedHashMap<>();
        jdbcTemplate.query("""
                SELECT index_relation.relname AS index_name,
                       table_relation.relname AS table_name,
                       index_def.indisunique AS is_unique,
                       access_method.amname AS access_method,
                       pg_get_indexdef(index_def.indexrelid) AS key_definition,
                       COALESCE(
                           pg_get_expr(index_def.indpred, index_def.indrelid),
                           ''
                       ) AS predicate
                FROM pg_index index_def
                JOIN pg_class index_relation
                  ON index_relation.oid = index_def.indexrelid
                JOIN pg_class table_relation
                  ON table_relation.oid = index_def.indrelid
                JOIN pg_namespace namespace
                  ON namespace.oid = table_relation.relnamespace
                JOIN pg_am access_method
                  ON access_method.oid = index_relation.relam
                WHERE namespace.nspname = 'public'
                """, (org.springframework.jdbc.core.RowCallbackHandler) resultSet -> indexes.put(
                resultSet.getString("index_name"),
                new IndexMetadata(
                        resultSet.getString("table_name"),
                        resultSet.getBoolean("is_unique"),
                        resultSet.getString("access_method"),
                        resultSet.getString("key_definition"),
                        resultSet.getString("predicate")
                )
        ));
        return indexes;
    }

    private void assertConstraintViolation(
            ThrowingCallable action,
            String expectedSqlState,
            String expectedConstraint
    ) {
        Throwable thrown = catchThrowable(action);
        assertThat(thrown)
                .isInstanceOf(DataIntegrityViolationException.class);
        SQLException sqlException = findSqlException(thrown);
        assertThat(sqlException == null)
                .as("PostgreSQL exception for %s", expectedConstraint)
                .isFalse();
        assertThat(sqlException.getSQLState()).isEqualTo(expectedSqlState);
        assertThat(sqlException.getMessage())
                .containsIgnoringCase(expectedConstraint);
    }

    private SQLException findSqlException(Throwable thrown) {
        Throwable current = thrown;
        while (current != null) {
            if (current instanceof SQLException sqlException) {
                return sqlException;
            }
            current = current.getCause();
        }
        return null;
    }

    private static void assertContainsFragments(
            String actual,
            List<String> fragments,
            String description
    ) {
        String normalized = normalize(actual);
        fragments.forEach(fragment -> assertThat(normalized)
                .as("%s contains %s", description, fragment)
                .contains(normalize(fragment)));
    }

    private static void assertOrderedFragments(
            String actual,
            List<String> fragments,
            String description
    ) {
        String normalized = normalize(actual);
        int cursor = -1;
        for (String fragment : fragments) {
            int index = normalized.indexOf(normalize(fragment), cursor + 1);
            assertThat(index)
                    .as("%s contains %s after position %s", description, fragment, cursor)
                    .isGreaterThan(cursor);
            cursor = index;
        }
    }

    private static String normalize(String value) {
        return value == null
                ? ""
                : value.toLowerCase(Locale.ROOT)
                        .replaceAll("\\s+", " ")
                        .trim();
    }

    private static IndexExpectation index(
            String table,
            boolean unique,
            String method,
            List<String> keyFragments,
            List<String> predicateFragments
    ) {
        return new IndexExpectation(
                table,
                unique,
                method,
                keyFragments,
                predicateFragments
        );
    }

    private record IndexExpectation(
            String table,
            boolean unique,
            String method,
            List<String> keyFragments,
            List<String> predicateFragments
    ) {
    }

    private record IndexMetadata(
            String table,
            boolean unique,
            String method,
            String keyDefinition,
            String predicate
    ) {
    }
}
