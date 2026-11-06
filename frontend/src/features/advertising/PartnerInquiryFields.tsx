import Ionicons from '@expo/vector-icons/Ionicons';
import { DateTimePickerAndroid } from '@react-native-community/datetimepicker';
import { useState } from 'react';
import {
  Modal,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { TAB_LABEL_FONT_SEMIBOLD } from '@/components/TabIcon';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  ERROR_COLOR,
  LABEL_COLOR,
  MODAL_SCRIM_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import { SEOUL_DISTRICTS, type PartnerFields, type PartnerFieldErrors } from './partnerInquiry';

export function PartnerInquiryFields({
  value,
  errors,
  allowedDistrictCodes,
  editable,
  onChange,
}: {
  value: PartnerFields;
  errors: PartnerFieldErrors;
  allowedDistrictCodes: readonly string[];
  editable: boolean;
  onChange: (patch: Partial<PartnerFields>) => void;
}) {
  const [regionsOpen, setRegionsOpen] = useState(false);
  const name = SEOUL_DISTRICTS.find(([code]) => code === value.desiredDistrict)?.[1];
  const date = () => {
    const selected = value.desiredDate
      ? new Date(`${value.desiredDate}T12:00:00+09:00`)
      : new Date();
    DateTimePickerAndroid.open({
      value: selected,
      mode: 'date',
      minimumDate: new Date(),
      onChange: (event, next) => {
        if (event.type === 'set' && next)
          onChange({
            desiredDate: `${next.getFullYear()}-${String(next.getMonth() + 1).padStart(2, '0')}-${String(next.getDate()).padStart(2, '0')}`,
          });
      },
    });
  };
  return (
    <View style={styles.group}>
      <View style={styles.field}>
        <Text style={styles.label}>
          희망 자치구 <Text style={styles.required}>필수</Text>
        </Text>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="희망 자치구 선택"
          accessibilityState={{ disabled: !editable, expanded: regionsOpen }}
          disabled={!editable}
          onPress={() => setRegionsOpen(true)}
          style={({ pressed }) => [styles.input, styles.row, pressed && styles.pressed]}
        >
          <Text style={styles.value}>{name ?? '자치구를 선택해 주세요'}</Text>
          <Ionicons accessible={false} name="chevron-down" size={18} color={DARK_GREEN_COLOR} />
        </Pressable>
        {errors.desiredDistrict ? (
          <Text accessibilityRole="alert" style={styles.error}>
            {errors.desiredDistrict}
          </Text>
        ) : null}
      </View>
      <View style={styles.field}>
        <Text style={styles.label}>
          희망 일정 <Text style={styles.optional}>선택</Text>
        </Text>
        {Platform.OS === 'android' ? (
          <View style={styles.row}>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="희망 일정 선택"
              disabled={!editable}
              onPress={date}
              style={({ pressed }) => [
                styles.input,
                styles.grow,
                styles.row,
                pressed && styles.pressed,
              ]}
            >
              <Text style={styles.value}>{value.desiredDate || '아직 미정이에요'}</Text>
              <Ionicons
                accessible={false}
                name="calendar-outline"
                size={18}
                color={DARK_GREEN_COLOR}
              />
            </Pressable>
            {value.desiredDate ? (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="희망 일정 미정으로 변경"
                disabled={!editable}
                onPress={() => onChange({ desiredDate: '' })}
                style={styles.clear}
              >
                <Text style={styles.label}>미정</Text>
              </Pressable>
            ) : null}
          </View>
        ) : (
          <TextInput
            accessibilityLabel="희망 일정"
            value={value.desiredDate}
            onChangeText={(desiredDate) => onChange({ desiredDate })}
            editable={editable}
            placeholder="YYYY-MM-DD · 미정이면 비워두세요"
            maxLength={10}
            style={styles.input}
          />
        )}
        {errors.desiredDate ? (
          <Text accessibilityRole="alert" style={styles.error}>
            {errors.desiredDate}
          </Text>
        ) : null}
      </View>
      <View style={styles.field}>
        <Text style={styles.label}>
          전용면적 <Text style={styles.optional}>선택 · ㎡</Text>
        </Text>
        <TextInput
          accessibilityLabel="전용면적 제곱미터"
          value={value.housingAreaSqm}
          onChangeText={(housingAreaSqm) => onChange({ housingAreaSqm })}
          editable={editable}
          keyboardType="decimal-pad"
          placeholder="예: 84.5"
          placeholderTextColor={LABEL_COLOR}
          maxLength={8}
          style={styles.input}
        />
        {errors.housingAreaSqm ? (
          <Text accessibilityRole="alert" style={styles.error}>
            {errors.housingAreaSqm}
          </Text>
        ) : null}
      </View>
      <View style={styles.field}>
        <Text style={styles.label}>
          요청 사항 <Text style={styles.optional}>선택</Text>
        </Text>
        <TextInput
          accessibilityLabel="상담 요청 사항"
          value={value.requestNote}
          onChangeText={(requestNote) => onChange({ requestNote })}
          editable={editable}
          multiline
          maxLength={500}
          autoComplete="off"
          importantForAutofill="no"
          placeholder="상담에 필요한 내용을 간단히 남겨 주세요"
          placeholderTextColor={LABEL_COLOR}
          style={[styles.input, styles.note]}
        />
        <Text style={styles.help}>상세 주소·비밀번호 등 민감한 정보는 적지 마세요.</Text>
        <Text style={styles.count}>{value.requestNote.length}/500</Text>
        {errors.requestNote ? (
          <Text accessibilityRole="alert" style={styles.error}>
            {errors.requestNote}
          </Text>
        ) : null}
      </View>
      <Text style={styles.help}>상담 신청은 견적 수락이나 서비스 계약이 아니에요.</Text>
      {regionsOpen && editable ? (
        <Modal transparent animationType="none" onRequestClose={() => setRegionsOpen(false)}>
          <View style={styles.scrim}>
            <View accessibilityViewIsModal style={styles.sheet}>
              <View style={styles.row}>
                <Text accessibilityRole="header" style={[styles.label, styles.grow]}>
                  상담 가능한 자치구
                </Text>
                <Pressable
                  accessibilityLabel="자치구 선택 닫기"
                  accessibilityRole="button"
                  onPress={() => setRegionsOpen(false)}
                  style={styles.clear}
                >
                  <Ionicons name="close" size={24} color={DARK_GREEN_COLOR} />
                </Pressable>
              </View>
              <ScrollView contentContainerStyle={styles.options}>
                {SEOUL_DISTRICTS.filter(([code]) => allowedDistrictCodes.includes(code)).map(
                  ([code, label]) => (
                    <Pressable
                      key={code}
                      accessibilityRole="radio"
                      accessibilityLabel={`${label} 선택`}
                      accessibilityState={{ selected: code === value.desiredDistrict }}
                      onPress={() => {
                        onChange({ desiredDistrict: code });
                        setRegionsOpen(false);
                      }}
                      style={({ pressed }) => [
                        styles.option,
                        code === value.desiredDistrict && styles.selected,
                        pressed && styles.pressed,
                      ]}
                    >
                      <Text style={styles.value}>{label}</Text>
                      {code === value.desiredDistrict ? (
                        <Ionicons
                          accessible={false}
                          name="checkmark"
                          size={20}
                          color={DARK_GREEN_COLOR}
                        />
                      ) : null}
                    </Pressable>
                  ),
                )}
              </ScrollView>
            </View>
          </View>
        </Modal>
      ) : null}
    </View>
  );
}
const styles = StyleSheet.create({
  group: { gap: 20 },
  field: { gap: 8 },
  label: {
    fontFamily: TAB_LABEL_FONT_SEMIBOLD,
    fontSize: 14,
    lineHeight: 22,
    color: DARK_GREEN_COLOR,
  },
  required: { fontSize: 12, color: DARK_GREEN_COLOR },
  optional: { fontSize: 12, color: LABEL_COLOR },
  value: { fontSize: 16, lineHeight: 24, color: DARK_GREEN_COLOR },
  input: {
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 16,
    minHeight: 52,
    paddingHorizontal: 16,
    paddingVertical: 12,
    fontSize: 16,
    lineHeight: 24,
    color: DARK_GREEN_COLOR,
  },
  row: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 },
  grow: { flex: 1 },
  clear: { minHeight: 48, minWidth: 48, alignItems: 'center', justifyContent: 'center' },
  note: { minHeight: 112, textAlignVertical: 'top' },
  help: { fontSize: 13, lineHeight: 21, color: LABEL_COLOR },
  count: { fontSize: 12, lineHeight: 18, color: LABEL_COLOR, textAlign: 'right' },
  error: { fontSize: 13, lineHeight: 21, color: ERROR_COLOR },
  pressed: { opacity: 0.7 },
  scrim: { flex: 1, justifyContent: 'center', padding: 24, backgroundColor: MODAL_SCRIM_COLOR },
  sheet: {
    backgroundColor: SURFACE_COLOR,
    borderRadius: 24,
    padding: 20,
    maxHeight: '80%',
    width: '100%',
    maxWidth: 480,
    alignSelf: 'center',
  },
  options: { gap: 8, paddingVertical: 8 },
  option: {
    minHeight: 48,
    borderRadius: 12,
    paddingHorizontal: 16,
    paddingVertical: 12,
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
  },
  selected: { backgroundColor: SOFT_GREEN_COLOR },
});
