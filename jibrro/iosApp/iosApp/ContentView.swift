import SwiftUI
import JibroShared

/// Walking skeleton: proves Kotlin (shared) → framework → Xcode → Swift → screen works end to end.
struct ContentView: View {
    // Coordinates of two neighboring stations on line 8, taken from stationList.json.
    private let moran = (name: "모란", lat: 37.433824, lng: 127.129837)
    private let dandae = (name: "단대오거리", lat: 37.44521, lng: 127.156866)

    /// Computed by the Kotlin function shared/commonMain/.../util/DistanceUtil.kt
    private var meters: Double {
        DistanceUtilKt.distanceInMeters(lat1: moran.lat, lon1: moran.lng, lat2: dandae.lat, lon2: dandae.lng)
    }

    var body: some View {
        VStack(spacing: 16) {
            Text("Jibro")
                .font(.largeTitle.bold())
            Text("shared 모듈(Kotlin)이 계산한 거리")
                .font(.subheadline)
                .foregroundStyle(.secondary)
            Text("\(moran.name) ↔ \(dandae.name)")
                .font(.title3)
            Text(String(format: "%.0f m", meters))
                .font(.system(size: 44, weight: .bold, design: .rounded))
                .foregroundStyle(.blue)
        }
        .padding()
    }
}

#Preview {
    ContentView()
}
