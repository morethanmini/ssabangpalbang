import 'leaflet/dist/leaflet.css';

import L from 'leaflet';
import { useEffect, useMemo } from 'react';
import { MapContainer, Marker, TileLayer, useMap } from 'react-leaflet';

import { BRAND, SOFT_SHADOW } from '@/brand';

import { STATE_COLOR, STATE_LABEL, type MarkerView } from './overviewModel';

const SEOUL_CITY_HALL: [number, number] = [37.5665, 126.978];
const OSM_ATTRIBUTION =
  '© <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noreferrer">OpenStreetMap</a> contributors';

export interface FieldVisitMapPanelProps {
  markers: readonly MarkerView[];
  selectedApartmentId: number | null;
  onSelectApartment: (apartmentId: number) => void;
  height?: number;
}

/** 단지 중심점 마커만 그린다. 참여자 개인 위치·이동 경로는 데이터에 없으므로 그릴 수 없다. */
function markerIcon(marker: MarkerView, selected: boolean) {
  const size = selected ? 34 : 28;
  const ring = selected ? `0 0 0 3px ${BRAND.text}` : SOFT_SHADOW;
  return L.divIcon({
    className: '',
    html:
      `<div title="${STATE_LABEL[marker.state]}" style="width:${size}px;height:${size}px;border-radius:50%;` +
      `background:${STATE_COLOR[marker.state]};color:${BRAND.surface};border:3px solid ${BRAND.surface};` +
      `box-shadow:${ring};display:flex;align-items:center;justify-content:center;font-weight:700;font-size:13px;">` +
      `${marker.total}</div>`,
    iconSize: [size, size],
    iconAnchor: [size / 2, size / 2],
  });
}

function FitToMarkers({
  markers,
  selectedApartmentId,
}: Pick<FieldVisitMapPanelProps, 'markers' | 'selectedApartmentId'>) {
  const map = useMap();
  useEffect(() => {
    const selected = markers.find((m) => m.apartmentId === selectedApartmentId);
    if (selected) {
      map.setView([selected.latitude, selected.longitude], Math.max(map.getZoom(), 15));
    } else if (markers.length > 0) {
      map.fitBounds(
        L.latLngBounds(markers.map((m) => [m.latitude, m.longitude] as [number, number])),
        {
          padding: [40, 40],
          maxZoom: 16,
        },
      );
    }
  }, [map, markers, selectedApartmentId]);
  return null;
}

export default function FieldVisitMapPanel({
  markers,
  selectedApartmentId,
  onSelectApartment,
  height = 420,
}: FieldVisitMapPanelProps) {
  const icons = useMemo(
    () =>
      new Map(
        markers.map((m) => [m.apartmentId, markerIcon(m, m.apartmentId === selectedApartmentId)]),
      ),
    [markers, selectedApartmentId],
  );
  return (
    <MapContainer
      center={SEOUL_CITY_HALL}
      zoom={11}
      style={{ height, width: '100%', borderRadius: 8 }}
    >
      <TileLayer
        attribution={OSM_ATTRIBUTION}
        url="https://tile.openstreetmap.org/{z}/{x}/{y}.png"
      />
      {markers.map((marker) => (
        <Marker
          key={marker.apartmentId}
          position={[marker.latitude, marker.longitude]}
          icon={icons.get(marker.apartmentId)}
          eventHandlers={{ click: () => onSelectApartment(marker.apartmentId) }}
          title={`${marker.apartmentName} (${marker.total}건)`}
        />
      ))}
      <FitToMarkers markers={markers} selectedApartmentId={selectedApartmentId} />
    </MapContainer>
  );
}
