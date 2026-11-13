/** 모든 expo 측위 진입점에 서비스 동의와 늦은 결과 차단을 적용한다. */
import * as NativeLocation from 'expo-location';
import { appAlert } from '@/components/AppDialog';
import { isCoreTrack } from '@/lib/releaseTrack';
import { locationConsent } from './service';

export {
  Accuracy,
  PermissionStatus,
  hasServicesEnabledAsync,
  hasStartedLocationUpdatesAsync,
  stopLocationUpdatesAsync,
} from 'expo-location';
export type { LocationObject, LocationSubscription } from 'expo-location';

const denied = (): NativeLocation.LocationPermissionResponse => ({
  status: NativeLocation.PermissionStatus.DENIED,
  granted: false,
  canAskAgain: true,
  expires: 'never',
});
const assertAllowed = () => {
  if (isCoreTrack || !locationConsent.allowed())
    throw Error('위치정보 이용 동의가 필요해요. 설정에서 확인해 주세요.');
};

export async function getForegroundPermissionsAsync() {
  if (isCoreTrack) return denied();
  try {
    await locationConsent.load();
  } catch {
    return denied();
  }
  if (!locationConsent.allowed()) return denied();
  const result = await NativeLocation.getForegroundPermissionsAsync();
  return locationConsent.allowed() ? result : denied();
}

export async function requestForegroundPermissionsAsync() {
  try {
    if (isCoreTrack || !(await locationConsent.ensure())) return denied();
    const result = await NativeLocation.requestForegroundPermissionsAsync();
    return locationConsent.allowed() ? result : denied();
  } catch {
    appAlert(
      '위치 이용을 시작하지 못했어요',
      '서비스 동의 상태를 저장·조회하지 못했어요. 설정에서 다시 확인해 주세요. 직접 단지 검색은 계속 이용할 수 있어요.',
    );
    return denied();
  }
}

function validPosition(position: NativeLocation.LocationObject) {
  const { latitude, longitude, accuracy } = position.coords;
  return (
    Number.isFinite(latitude) &&
    Math.abs(latitude) <= 90 &&
    Number.isFinite(longitude) &&
    Math.abs(longitude) <= 180 &&
    accuracy !== null &&
    Number.isFinite(accuracy) &&
    accuracy >= 0 &&
    accuracy <= 100 &&
    Number.isFinite(position.timestamp) &&
    Date.now() - position.timestamp >= -30_000 &&
    Date.now() - position.timestamp <= 120_000
  );
}

export async function getCurrentPositionAsync(options?: NativeLocation.LocationOptions) {
  assertAllowed();
  const owner = locationConsent.getSnapshot();
  if (!(await NativeLocation.hasServicesEnabledAsync()))
    throw Error('기기의 위치 서비스를 켜 주세요.');
  // watch 구독으로 한 점만 읽어, 철회·타임아웃 시 네이티브 측위도 취소할 수 있게 한다.
  const result = await new Promise<NativeLocation.LocationObject>((resolve, reject) => {
    let subscription: NativeLocation.LocationSubscription | undefined;
    let settled = false;
    const cleanup = () => {
      clearTimeout(timer);
      unsubscribe();
      subscription?.remove();
    };
    const finish = (position?: NativeLocation.LocationObject) => {
      if (settled) return;
      settled = true;
      cleanup();
      if (position) resolve(position);
      else reject(Error('위치 측정을 중지했어요. 다시 시도해 주세요.'));
    };
    const unsubscribe = locationConsent.subscribe(() => {
      if (owner !== locationConsent.getSnapshot() || !locationConsent.allowed()) finish();
    });
    const timer = setTimeout(() => finish(), 15_000);
    if (owner !== locationConsent.getSnapshot() || !locationConsent.allowed()) {
      finish();
      return;
    }
    void NativeLocation.watchPositionAsync(options ?? {}, (position) => finish(position))
      .then((value) => {
        subscription = value;
        if (settled) value.remove();
      })
      .catch(() => finish());
  });
  assertAllowed();
  if (owner !== locationConsent.getSnapshot() || !validPosition(result))
    throw Error('정확한 최신 위치를 확인하지 못했어요. 다시 시도해 주세요.');
  return result;
}

export async function getLastKnownPositionAsync(options?: NativeLocation.LocationLastKnownOptions) {
  assertAllowed();
  const owner = locationConsent.getSnapshot();
  const result = await NativeLocation.getLastKnownPositionAsync({
    maxAge: 120_000,
    requiredAccuracy: 100,
    ...options,
  });
  assertAllowed();
  return owner === locationConsent.getSnapshot() && result && validPosition(result) ? result : null;
}

export async function watchHeadingAsync(callback: NativeLocation.LocationHeadingCallback) {
  assertAllowed();
  const owner = locationConsent.getSnapshot();
  const subscription = await NativeLocation.watchHeadingAsync((value) => {
    if (owner === locationConsent.getSnapshot() && locationConsent.allowed()) callback(value);
  });
  const unsubscribe = locationConsent.subscribe(() => {
    if (!locationConsent.allowed()) subscription.remove();
  });
  if (owner !== locationConsent.getSnapshot() || !locationConsent.allowed()) subscription.remove();
  return {
    remove: () => {
      unsubscribe();
      subscription.remove();
    },
  };
}

export async function startLocationUpdatesAsync(
  name: string,
  options?: NativeLocation.LocationTaskOptions,
) {
  assertAllowed();
  const owner = locationConsent.getSnapshot();
  await NativeLocation.startLocationUpdatesAsync(name, options);
  if (owner !== locationConsent.getSnapshot() || !locationConsent.allowed()) {
    await NativeLocation.stopLocationUpdatesAsync(name);
    throw Error('위치정보 이용이 중지됐어요.');
  }
}
