import { useRouter } from 'expo-router';
import { Pressable, Text } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { RulesBody } from '@/features/communityRules/CommunityRules';
export default function CommunityRulesScreen() {
  const router = useRouter();
  return (
    <SafeAreaView style={{ flex: 1, backgroundColor: '#fff' }}>
      <Pressable accessibilityRole="button" onPress={() => router.back()} accessibilityLabel="이용 규칙 닫기" style={{ alignSelf: 'flex-start', paddingHorizontal: 20, minHeight: 48, justifyContent: 'center' }}>
        <Text>닫기</Text>
      </Pressable>
      <RulesBody />
    </SafeAreaView>
  );
}
