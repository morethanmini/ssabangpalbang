import { useRouter } from 'expo-router';
import { Pressable, Text } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { RulesBody } from '@/features/communityRules/CommunityRules';
export default function CommunityRulesScreen() {
  const router = useRouter();
  return (
    <SafeAreaView style={{ flex: 1, backgroundColor: '#fff' }}>
      <Pressable accessibilityRole="button" onPress={() => router.back()} style={{ padding: 20 }}>
        <Text>닫기</Text>
      </Pressable>
      <RulesBody />
    </SafeAreaView>
  );
}
