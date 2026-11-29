package net.broodjeaap.momrun.game

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val FLOATS_PER_VERTEX = 6
private const val STRIDE = FLOATS_PER_VERTEX * 4

/** An indexed triangle mesh with a position and a normal per vertex, stored in GPU buffers. */
class Mesh(vertices: FloatArray, indices: ShortArray) {
    private val count = indices.size
    private val vbo: Int
    private val ibo: Int

    init {
        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        vbo = ids[0]
        ibo = ids[1]
        val vertexData = ByteBuffer.allocateDirect(vertices.size * 4).order(ByteOrder.nativeOrder())
            .asFloatBuffer().put(vertices).position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vertices.size * 4, vertexData, GLES20.GL_STATIC_DRAW)
        val indexData = ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.nativeOrder())
            .asShortBuffer().put(indices).position(0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, indexData, GLES20.GL_STATIC_DRAW)
    }

    fun draw(positionAttribute: Int, normalAttribute: Int) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glVertexAttribPointer(positionAttribute, 3, GLES20.GL_FLOAT, false, STRIDE, 0)
        GLES20.glVertexAttribPointer(normalAttribute, 3, GLES20.GL_FLOAT, false, STRIDE, 12)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, count, GLES20.GL_UNSIGNED_SHORT, 0)
    }
}

private class MeshBuilder {
    private var vertices = FloatArray(256)
    private var vertexFloats = 0
    private var indices = ShortArray(256)
    private var indexCount = 0

    fun vertex(px: Float, py: Float, pz: Float, nx: Float, ny: Float, nz: Float): Int {
        if (vertexFloats + FLOATS_PER_VERTEX > vertices.size) vertices = vertices.copyOf(vertices.size * 2)
        vertices[vertexFloats++] = px
        vertices[vertexFloats++] = py
        vertices[vertexFloats++] = pz
        vertices[vertexFloats++] = nx
        vertices[vertexFloats++] = ny
        vertices[vertexFloats++] = nz
        return vertexFloats / FLOATS_PER_VERTEX - 1
    }

    fun triangle(a: Int, b: Int, c: Int) {
        if (indexCount + 3 > indices.size) indices = indices.copyOf(indices.size * 2)
        indices[indexCount++] = a.toShort()
        indices[indexCount++] = b.toShort()
        indices[indexCount++] = c.toShort()
    }

    fun quad(a: Int, b: Int, c: Int, d: Int) {
        triangle(a, b, c)
        triangle(a, c, d)
    }

    fun build() = Mesh(vertices.copyOf(vertexFloats), indices.copyOf(indexCount))
}

/** Cube with sides of 1, centred on the origin. */
fun boxMesh(): Mesh = MeshBuilder().apply {
    for (axis in 0..2) for (sign in intArrayOf(-1, 1)) {
        // n is the face normal, u and v span the face.
        val n = FloatArray(3).also { it[axis] = sign.toFloat() }
        val u = FloatArray(3).also { it[(axis + 1) % 3] = 0.5f }
        val v = FloatArray(3).also { it[(axis + 2) % 3] = 0.5f }
        val corners = IntArray(4) { i ->
            val su = if (i == 0 || i == 3) -1f else 1f
            val sv = if (i < 2) -1f else 1f
            vertex(
                n[0] * 0.5f + u[0] * su + v[0] * sv,
                n[1] * 0.5f + u[1] * su + v[1] * sv,
                n[2] * 0.5f + u[2] * su + v[2] * sv,
                n[0], n[1], n[2],
            )
        }
        quad(corners[0], corners[1], corners[2], corners[3])
    }
}.build()

/** Sphere with radius 1, centred on the origin. */
fun sphereMesh(rings: Int = 10, segments: Int = 16): Mesh = MeshBuilder().apply {
    for (ring in 0..rings) {
        val theta = PI * ring / rings
        for (segment in 0..segments) {
            val phi = 2 * PI * segment / segments
            val x = (sin(theta) * cos(phi)).toFloat()
            val y = cos(theta).toFloat()
            val z = (sin(theta) * sin(phi)).toFloat()
            vertex(x, y, z, x, y, z)
        }
    }
    for (ring in 0 until rings) for (segment in 0 until segments) {
        val a = ring * (segments + 1) + segment
        val b = a + segments + 1
        quad(a, b, b + 1, a + 1)
    }
}.build()

/**
 * Closed (truncated) cone around the y axis from [bottomY] to [topY]; with equal radii it is a
 * cylinder.
 */
fun cylinderMesh(bottomY: Float, topY: Float, bottomRadius: Float, topRadius: Float, segments: Int = 14): Mesh =
    MeshBuilder().apply {
        val slope = (bottomRadius - topRadius) / (topY - bottomY)
        val normalScale = 1f / sqrt(1f + slope * slope)
        val sides = IntArray(segments + 1)
        for (segment in 0..segments) {
            val angle = 2 * PI * segment / segments
            val c = cos(angle).toFloat()
            val s = sin(angle).toFloat()
            sides[segment] = vertex(c * bottomRadius, bottomY, s * bottomRadius, c * normalScale, slope * normalScale, s * normalScale)
            vertex(c * topRadius, topY, s * topRadius, c * normalScale, slope * normalScale, s * normalScale)
        }
        for (segment in 0 until segments) {
            val a = sides[segment]
            val b = sides[segment + 1]
            quad(a, b, b + 1, a + 1)
        }
        for ((y, radius, ny) in listOf(Triple(bottomY, bottomRadius, -1f), Triple(topY, topRadius, 1f))) {
            val center = vertex(0f, y, 0f, 0f, ny, 0f)
            for (segment in 0..segments) {
                val angle = 2 * PI * segment / segments
                vertex(cos(angle).toFloat() * radius, y, sin(angle).toFloat() * radius, 0f, ny, 0f)
            }
            for (segment in 0 until segments) triangle(center, center + 1 + segment, center + 2 + segment)
        }
    }.build()

/** Triangular prism for roofs: 1 wide along x, ridge at y = 1 running along z, 1 deep. */
fun prismMesh(): Mesh = MeshBuilder().apply {
    val slopeNormal = 1f / sqrt(1.25f)
    for (side in intArrayOf(-1, 1)) {
        val nx = side * slopeNormal
        val ny = 0.5f * slopeNormal
        quad(
            vertex(side * 0.5f, 0f, -0.5f, nx, ny, 0f),
            vertex(side * 0.5f, 0f, 0.5f, nx, ny, 0f),
            vertex(0f, 1f, 0.5f, nx, ny, 0f),
            vertex(0f, 1f, -0.5f, nx, ny, 0f),
        )
    }
    for (end in intArrayOf(-1, 1)) {
        val z = end * 0.5f
        triangle(
            vertex(-0.5f, 0f, z, 0f, 0f, end.toFloat()),
            vertex(0.5f, 0f, z, 0f, 0f, end.toFloat()),
            vertex(0f, 1f, z, 0f, 0f, end.toFloat()),
        )
    }
    quad(
        vertex(-0.5f, 0f, -0.5f, 0f, -1f, 0f),
        vertex(0.5f, 0f, -0.5f, 0f, -1f, 0f),
        vertex(0.5f, 0f, 0.5f, 0f, -1f, 0f),
        vertex(-0.5f, 0f, 0.5f, 0f, -1f, 0f),
    )
}.build()
