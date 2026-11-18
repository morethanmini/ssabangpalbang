import { describe, expect, it } from 'vitest';

import {
  COORDINATE_DEFAULT_CENTER,
  COORDINATE_DEFAULT_LEVEL,
  COORDINATE_FOLLOW_LEVEL,
  COORDINATE_MARKER_LEVEL,
  boundsContain,
  coordinatePositionOf,
  followCoordinateView,
  initialCoordinateView,
  insetBounds,
  isComfortablyVisible,
  isCoordinateEditable,
  pickedCoordinate,
  roundCoordinate,
} from './kakaoCoordinateView';

const VIEW = { south: 37.5, west: 127.0, north: 37.6, east: 127.1 };

describe('좌표 확인', () => {
  it('유한수·범위 안이면 위치, 아니면 null', () => {
    expect(coordinatePositionOf(37.5012, 127.0361)).toEqual({
      latitude: 37.5012,
      longitude: 127.0361,
    });
    expect(coordinatePositionOf(null, 127)).toBeNull();
    expect(coordinatePositionOf(37.5, undefined)).toBeNull();
    expect(coordinatePositionOf(Number.NaN, 127)).toBeNull();
    expect(coordinatePositionOf(91, 127)).toBeNull();
    expect(coordinatePositionOf(37.5, 181)).toBeNull();
  });

  it('소수 7자리로 반올림한다', () => {
    expect(roundCoordinate(37.123456789)).toBe(37.1234568);
    expect(roundCoordinate(127.00000001)).toBe(127);
  });
});

describe('편집 가능 여부·고른 좌표', () => {
  const onChange = () => undefined;

  it('읽기 전용이 아니고 onChange 가 있을 때만 편집할 수 있다', () => {
    expect(isCoordinateEditable(false, onChange)).toBe(true);
    expect(isCoordinateEditable(undefined, onChange)).toBe(true);
    expect(isCoordinateEditable(true, onChange)).toBe(false);
    expect(isCoordinateEditable(false, undefined)).toBe(false);
  });

  it('지도 클릭·드래그 좌표는 소수 7자리로 넘긴다', () => {
    expect(pickedCoordinate(37.500123456, 127.036123456, true)).toEqual({
      latitude: 37.5001235,
      longitude: 127.0361235,
    });
  });

  it('편집할 수 없으면 좌표를 넘기지 않는다', () => {
    expect(pickedCoordinate(37.5, 127, false)).toBeNull();
    expect(pickedCoordinate(Number.NaN, 127, true)).toBeNull();
  });
});

describe('처음 화면', () => {
  it('좌표가 있으면 그 위치를 가까이(레벨 3)', () => {
    expect(initialCoordinateView({ latitude: 37.55, longitude: 126.86 })).toEqual({
      center: { latitude: 37.55, longitude: 126.86 },
      level: COORDINATE_MARKER_LEVEL,
    });
  });

  it('좌표가 없으면 서울 기본 화면', () => {
    expect(initialCoordinateView(null)).toEqual({
      center: COORDINATE_DEFAULT_CENTER,
      level: COORDINATE_DEFAULT_LEVEL,
    });
  });
});

describe('화면 안쪽 판단', () => {
  it('사방 15% 를 뺀 범위 안에 있어야 보인다고 본다', () => {
    const inset = insetBounds(VIEW, 0.15);
    expect(inset.south).toBeCloseTo(37.515);
    expect(inset.north).toBeCloseTo(37.585);
    expect(inset.west).toBeCloseTo(127.015);
    expect(inset.east).toBeCloseTo(127.085);
    expect(boundsContain(VIEW, { latitude: 37.505, longitude: 127.05 })).toBe(true);
    expect(isComfortablyVisible(VIEW, { latitude: 37.55, longitude: 127.05 })).toBe(true);
    expect(isComfortablyVisible(VIEW, { latitude: 37.505, longitude: 127.05 })).toBe(false);
    expect(isComfortablyVisible(VIEW, { latitude: 37.7, longitude: 127.05 })).toBe(false);
  });

  it('범위를 못 읽으면 보이지 않는다고 본다', () => {
    expect(isComfortablyVisible(null, { latitude: 37.55, longitude: 127.05 })).toBe(false);
  });
});

describe('바깥 좌표 변화 따라가기', () => {
  const position = { latitude: 37.55, longitude: 127.05 };

  it('좌표가 없으면 옮기지 않는다', () => {
    expect(followCoordinateView({ position: null, level: 8, visible: false })).toBeNull();
  });

  it('가까이 보고 있고 화면 안쪽이면 옮기지 않는다(클릭·드래그 직후 화면 유지)', () => {
    expect(followCoordinateView({ position, level: 3, visible: true })).toBeNull();
    expect(followCoordinateView({ position, level: 5, visible: true })).toBeNull();
  });

  it('서울 전체처럼 멀리 보고 있으면 마커로 확대해 옮긴다', () => {
    expect(followCoordinateView({ position, level: 8, visible: true })).toEqual({
      center: position,
      level: COORDINATE_FOLLOW_LEVEL,
    });
  });

  it('화면 밖·가장자리면 옮기고, 더 가까이 보고 있었으면 그 레벨을 유지한다', () => {
    expect(followCoordinateView({ position, level: 2, visible: false })).toEqual({
      center: position,
      level: 2,
    });
    expect(followCoordinateView({ position, level: 5, visible: false })).toEqual({
      center: position,
      level: COORDINATE_FOLLOW_LEVEL,
    });
  });
});
