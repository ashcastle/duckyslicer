# 휴대폰으로 출력 전 확인하기

## 슬라이싱이 잘됐는지 어디서 확인하나요?

1. **미리 보기 → 전체**에서 외곽과 빈 공간을 먼저 봅니다. 실제 G-code 압출 경로에서 표면을 간추리므로 작은 틈이 보이지 않을 수 있습니다.
2. **첫 층**에서 모델 바닥과 브림이 이어지는지 확인합니다. **단면**을 열어 원하는 높이에서 내부 채움과 벽 두께를 살펴봅니다. 빈 층과 필터로 가려진 선은 따로 표시합니다.
3. **한 줄씩 보기**에서 특정 선을 누르면 원래 명령, 위치, 압출량 변화와 지정 속도를 확인할 수 있습니다. 화면 전체에 모든 이동을 동시에 그리지 않습니다.

전체 표면은 최대 40,000개 기록, 이동 상세는 한 페이지에 최대 16,384개 원본 명령으로 제한합니다. 호 하나는 한 명령으로 선택합니다. [경로를 읽고 간추리는 방식](NATIVE_RUNTIME.md#bounded-surface-preview)에 예외가 정리돼 있습니다.

## 증상을 보고 설정 바꾸기

**슬라이스 → AI**에서 증상을 적거나 설치 없이 목록에서 고릅니다. 한 번에 한 가지 변경을 선택하고, 숫자를 눌러 조정한 후 복사본에서 먼저 비교할 수 있습니다. [출력 도우미 사용법과 학습 근거](ADVISOR.ko.md)에서 지원 범위를 확인하세요.

아래 예시는 16KB 페이지 크기의 ARM64 Android 에뮬레이터에서 27 mm 정육면체를 두 판으로 슬라이싱한 결과입니다. “찍다가 모서리가 떠요”를 분석한 뒤 추천값 **4 mm**를 눌러 **6 mm**로 바꾸고 **복사본에 적용**을 선택했습니다. **모든 플레이트 슬라이스**가 끝나면 **미리 보기**에서 예상 시간을 눌러 두 판의 차이를 확인할 수 있습니다.

| 판 | 외부 브림 | G-code에 브림 구간 | 예상 사용량 | 예상 시간 |
| --- | --- | --- | --- | --- |
| 원본 | 없음 | 없음 | 7.52 g | 20분 40초 |
| 복사본 | 6 mm | 있음 | 7.74 g | 21분 19초 |

두 판 모두 135층이며 복사본에만 바깥쪽 브림 경로가 생겼습니다. 출력 예상 시간은 39초 늘었습니다. 재료 사용량은 판마다 반올림해 표시하므로 표시값끼리 뺀 결과와 앱의 차이 표시가 0.01 g 다를 수 있습니다. 실제 출력물의 들뜸이 줄었는지는 확인하지 않았습니다.

## 프린터와 비평면 기능의 범위

- OctoPrint와 Klipper의 Moonraker에서 읽은 값은 프린터 설정 화면에서 비교한 뒤 프로젝트에 적용합니다. 판 형태와 크기는 실물과 대조하세요.
- 비평면 마감은 완만한 최상면 일부에서만 Z와 압출량을 조정합니다. 첫 층과 벽, 이동 구간은 기존 경로를 유지합니다. 히터 블록, 덕트, 보조 노즐의 간섭까지 검증하지 않습니다. [동작 조건과 한계](NATIVE_RUNTIME.md#experimental-non-planar-top-finishing)를 먼저 읽어주세요.

## 공개 구현에서 검토한 지점

GitHub 저장소 34곳에서 코드와 설명 문서 42개를 확인했습니다. 비교 대상의 구현 범위와 이 앱에 적용된 동작은 다릅니다. 속도 순위나 실물 품질 비교는 하지 않았습니다.

| 확인한 지점 | 참고한 구현 | 모바일에서 채택한 동작 |
| --- | --- | --- |
| 설정 찾기와 여러 판 | [PrusaSlicer 설정 검색](https://github.com/prusa3d/PrusaSlicer/blob/e45e1e9d08781ef3aac1bfaed6af4be1e14b23fb/src/slic3r/GUI/Search.cpp), [Bambu Studio 판 상태](https://github.com/bambulab/BambuStudio/blob/e80c5de18619d4a242c687fe2684c53fe4501ed9/src/slic3r/GUI/PartPlate.cpp) | 관련 설정 바로 열기, 판별 결과와 복사본 비교 |
| 경로 확인 | [Cura 시뮬레이션](https://github.com/Ultimaker/Cura/blob/8169ee22b0a4a6d7b9c740586c6d35ada726cca4/plugins/SimulationView/SimulationView.py), [Bambu Studio 이동 슬라이더](https://github.com/bambulab/BambuStudio/blob/e80c5de18619d4a242c687fe2684c53fe4501ed9/src/slic3r/GUI/GCodeViewer.cpp) | 전체 보기와 특정 구간의 명령 확인을 분리 |
| 배치와 방향 | [OrcaSlicer 배치](https://github.com/OrcaSlicer/OrcaSlicer/blob/9fcf653ea65b5069580774db23ab74086d0ebf56/src/libslic3r/Arrange.cpp), [Tweaker 방향 탐색](https://github.com/ChristophSchranz/Tweaker-3/blob/d444290a732b8b72d10a701feed4e36a5284897d/MeshTweaker.py) | 배치와 방향을 제안하고 사용자가 선택 |
| 로컬 프린터 | [Moonraker 서비스 검색](https://github.com/Arksine/moonraker/blob/73e8d797660c157ba5740820bef4238c5537e731/moonraker/components/zeroconf.py), [OctoPrint 서비스 검색](https://github.com/OctoPrint/OctoPrint/blob/7bcf9431e3d9fa06484fcebc24dda7fb41ac2c5e/src/octoprint/plugins/discovery/__init__.py) | 로컬 장치를 찾은 뒤 저장한 연결에서 설정 조회 |
| 곡면 경로 | [Slic3r 비평면 실험](https://github.com/Zip-o-mat/Slic3r/blob/f898061a448f00545ccef24e8ac8b037e1d44867/xs/src/libslic3r/PrintObject.cpp), [Unlayered 최상면](https://github.com/Unlayered3D/Unlayered-Slicer/blob/0eb63cfa46c84bd01143cb78c9557384b6a6dff7/src/libslic3r/NonplanarTop.hpp) | 제한된 최상면에만 적용하고 적용 여부 표시 |
