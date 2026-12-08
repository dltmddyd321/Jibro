import SwiftUI
import JibroShared

struct ContentView: View {
    // Kotlin use cases from `shared`, fed with the Swift repository.
    private let repository = BundleStationRepository()
    private var search: StationSearchUseCase { StationSearchUseCase(stationRepository: repository) }
    private var closest: GetClosestStationUseCase { GetClosestStationUseCase(stationRepository: repository) }

    // Starts empty; `-searchKeyword 모란` as a launch argument pre-fills it (handy for testing).
    @State private var keyword = UserDefaults.standard.string(forKey: "searchKeyword") ?? ""

    // A sample point near Moran station until real location arrives (CoreLocation, later).
    private let sample = (lat: 37.4321, lng: 127.1290)

    // Two neighboring stations on line 8 (part 3's walking skeleton).
    private let moran = (name: "모란", lat: 37.433824, lng: 127.129837)
    private let dandae = (name: "단대오거리", lat: 37.44521, lng: 127.156866)

    private var results: [SubwayStation] {
        search.searchByKeyword(keyword: keyword.trimmingCharacters(in: .whitespaces))
    }

    var body: some View {
        NavigationStack {
            List {
                if keyword.isEmpty {
                    Section("shared 모듈(Kotlin)로 계산") {
                        LabeledContent("\(moran.name) ↔ \(dandae.name)") {
                            Text(String(format: "%.0f m", DistanceUtilKt.distanceInMeters(
                                lat1: moran.lat, lon1: moran.lng, lat2: dandae.lat, lon2: dandae.lng
                            )))
                        }
                        if let station = closest.invoke(lat: sample.lat, lng: sample.lng) {
                            LabeledContent("예시 위치에서 가장 가까운 역") {
                                Text("\(station.name) · \(station.line)")
                            }
                        }
                    }
                }
                Section(keyword.isEmpty ? "전체 역 \(results.count)개" : "검색 결과 \(results.count)개") {
                    ForEach(results, id: \.self) { station in
                        StationRow(station: station)
                    }
                }
            }
            .navigationTitle("Jibro")
            .searchable(text: $keyword, prompt: "역 이름 검색")
        }
    }
}

private struct StationRow: View {
    let station: SubwayStation

    var body: some View {
        HStack {
            Text(station.name)
                .font(.body.weight(.semibold))
            Spacer()
            Text(station.line)
                .font(.caption.weight(.semibold))
                .padding(.horizontal, 8)
                .padding(.vertical, 3)
                .background(.blue.opacity(0.12), in: Capsule())
                .foregroundStyle(.blue)
        }
    }
}

#Preview {
    ContentView()
}
