import { Redirect, useRouter } from 'expo-router';

import { AdPreviewExperience } from '@/features/advertising/AdPreviewExperience';
import { APP_HOME_ROUTE, isCoreTrack } from '@/lib/releaseTrack';

export default function AdsPreviewScreen() {
  const router = useRouter();
  if (!__DEV__ || isCoreTrack) return <Redirect href={APP_HOME_ROUTE} />;
  return <AdPreviewExperience onBack={() => router.back()} />;
}
