package app.paperdiary.core.ink

import app.paperdiary.core.geom.Pt
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * 펜 입력 한 점. androidx.ink `StrokeInput`의 필드를 빠짐없이 담아요 (#227 확인 항목).
 * 좌표는 주인(속지 또는 위젯)의 로컬 mm예요.
 */
data class InputPoint(
    val x: Float,
    val y: Float,
    val elapsedTimeMillis: Long,
    val toolType: Int,          // 0 UNKNOWN · 1 MOUSE · 2 TOUCH · 3 STYLUS
    val pressure: Float,        // 없으면 -1
    val tiltRadians: Float,     // 없으면 -1
    val orientationRadians: Float, // 없으면 -1
) {
    val pt get() = Pt(x, y)
}

data class InputBatch(val strokeUnitLengthCm: Float, val points: List<InputPoint>)

/**
 * 획 입력 저장 형식 (StrokeEntity.inputs BLOB).
 *
 * 라이브러리 내부 형식에 기대지 않고 우리 형식으로 저장해요. androidx.ink가 알파 버전이라
 * 저장 형식이 바뀌어도 이미 쓴 필기가 깨지지 않게요.
 *
 *   'P' 'D' 버전(1) | 점 수(Int) | strokeUnitLengthCm(Float) | 점마다 x y t(Long) tool p tilt orient
 */
object InputCodec {
    private const val M0 = 'P'.code
    private const val M1 = 'D'.code
    const val VERSION = 1

    fun encode(b: InputBatch): ByteArray = ByteArrayOutputStream(16 + b.points.size * 28).also { bo ->
        DataOutputStream(bo).use { o ->
            o.writeByte(M0); o.writeByte(M1); o.writeByte(VERSION)
            o.writeInt(b.points.size)
            o.writeFloat(b.strokeUnitLengthCm)
            for (p in b.points) {
                o.writeFloat(p.x); o.writeFloat(p.y); o.writeLong(p.elapsedTimeMillis)
                o.writeByte(p.toolType); o.writeFloat(p.pressure)
                o.writeFloat(p.tiltRadians); o.writeFloat(p.orientationRadians)
            }
        }
    }.toByteArray()

    fun decode(bytes: ByteArray): InputBatch = DataInputStream(ByteArrayInputStream(bytes)).use { i ->
        require(i.readUnsignedByte() == M0 && i.readUnsignedByte() == M1) { "획 형식이 아니에요" }
        val v = i.readUnsignedByte()
        require(v <= VERSION) { "더 새 앱에서 쓴 획이에요 (형식 $v)" }
        val n = i.readInt()
        require(n in 0..1_000_000) { "점 수가 이상해요: $n" }
        val unit = i.readFloat()
        val pts = ArrayList<InputPoint>(n)
        repeat(n) {
            pts += InputPoint(
                x = i.readFloat(), y = i.readFloat(), elapsedTimeMillis = i.readLong(),
                toolType = i.readUnsignedByte(), pressure = i.readFloat(),
                tiltRadians = i.readFloat(), orientationRadians = i.readFloat(),
            )
        }
        InputBatch(unit, pts)
    }

    fun points(bytes: ByteArray): List<Pt> = decode(bytes).points.map { it.pt }

    /** ⑩-2 mapped(): 좌표만 바꾸고 나머지 필드는 그대로 옮겨요 */
    fun transform(bytes: ByteArray, f: (Pt) -> Pt): ByteArray {
        val b = decode(bytes)
        return encode(b.copy(points = b.points.map { p -> f(p.pt).let { q -> p.copy(x = q.x, y = q.y) } }))
    }
}
