import { useDistrictSummary } from '@/features/map/api/useDistrictSummary';
import { AdPreferencesPanel } from './AdPreferencesPanel';
import { useAdPreferences } from './useAdPreferences';

export function AdPreferencesSettings() {
  const settings = useAdPreferences();
  const districts = useDistrictSummary();
  return (
    <AdPreferencesPanel
      key={settings.scope}
      {...settings}
      onChange={settings.change}
      onRetry={() => {
        settings.retry();
        void districts.refetch();
      }}
      regions={(districts.data?.districts ?? [])
        .filter((district) => /^11\d{3}$/.test(district.districtCode))
        .map((district) => ({ code: district.districtCode, name: district.districtName }))}
    />
  );
}
