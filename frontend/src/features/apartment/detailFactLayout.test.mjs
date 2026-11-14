import assert from 'node:assert/strict';
import { test } from 'node:test';
import { DETAIL_ART_REST_Y, detailRailGap, detailArtStage, detailArtZoom, detailArtTravel } from './detailFactLayout.ts';

test('원래 한 열의 여백은 공간이 충분하면 그대로 유지한다', () => {
  assert.equal(detailRailGap(440, 332, 24), 24);
});
test('짧은 화면에서도 가로 위치를 옮기는 대신 간격을 줄인다', () => {
  assert.equal(detailRailGap(352, 332, 24), 10);
  assert.equal(detailRailGap(330, 332, 24), 4);
});

test('조감도 무대는 버튼 위에서 잘리지 않고 하단 탭 영역까지 이어진다', () => {
  for (const [width, height, insetTop, insetBottom] of [[360,680,24,0],[390,840,24,16],[430,932,28,34],[800,500,0,0]]) {
    const frame = detailArtStage(width,height,insetTop,insetBottom);
    const actionBottomY = height - Math.max(98,insetBottom+88);
    assert.ok(frame.top + frame.height > actionBottomY);
    assert.ok(frame.top + frame.height < height);
    assert.equal(frame.width,width+18);
  }
});
test('짧은 화면도 최소 높이 때문에 아트 하단이 화면 밖으로 밀리지 않는다', () => {
  const art = detailArtStage(360,620,32,16);
  assert.ok(art.top+art.height < 620);
});
test('상세 화면 조감도만 올리고 렌더 폭과 높이는 유지한다', () => {
  for (const [w,h,top,bottom] of [[390,840,24,16],[360,680,24,0],[430,932,28,34]]) {
    const header = Math.max(top + (h < 840 || w < 390 ? 146 : 160), h * 0.2);
    const art = detailArtStage(w,h,top,bottom);
    const lift = header + Math.min(44,h*0.055) - art.top;
    assert.ok(lift >= 20 && lift <= 24);
    assert.equal(art.width,w+18);
    assert.equal(art.height,h-header-Math.max(bottom+34,40));
  }
});
test('세로 서버 원본은 하단 도로가 버튼 쪽으로 이어지고 가로 사진은 기존 배율을 유지한다', () => {
  assert.equal(detailArtZoom(1.6),1.26);
  assert.equal(detailArtZoom(NaN),1.26);
  assert.ok(detailArtZoom(941/1672)>1.5);
  assert.ok(detailArtZoom(0.25)<=1.52);
});

test('옥수 조감도의 기존 중심은 유지하고 어느 비율에서도 상하 폭은 8dp를 넘지 않는다', () => {
  assert.equal(DETAIL_ART_REST_Y, (4 - 16) / 2);
  for (const ratio of [0.25,941/1672,1,1.6,3]) {
    const travel = detailArtTravel(ratio,330,580,true);
    assert.ok(travel > 0 && travel <= 8);
  }
  assert.ok(detailArtTravel(1.6,330,580,true) < detailArtTravel(941/1672,330,580,true));
});

test('대체 이미지·모션 줄이기·백그라운드·로딩 중에는 패닝하지 않는다', () => {
  for (const ratio of [0,NaN,Infinity,-1]) assert.equal(detailArtTravel(ratio,330,580,true),0);
  assert.equal(detailArtTravel(1,330,580,false),0);
});
