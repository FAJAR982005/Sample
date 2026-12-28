package com.vrbox.otgplayer.vr

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer

/** Program shader dengan cache lokasi atribut dan uniform. Dibuat dan dipakai di thread OpenGL. */
class GlProgram(vertexSource: String, fragmentSource: String) {
    private val id: Int = GLES20.glCreateProgram()
    private val locations = HashMap<String, Int>()

    init {
        GLES20.glAttachShader(id, compile(GLES20.GL_VERTEX_SHADER, vertexSource))
        GLES20.glAttachShader(id, compile(GLES20.GL_FRAGMENT_SHADER, fragmentSource))
        GLES20.glLinkProgram(id)
        val status = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "Link shader gagal: ${GLES20.glGetProgramInfoLog(id)}" }
    }

    fun use() = GLES20.glUseProgram(id)

    fun attribute(name: String) = locations.getOrPut(name) { GLES20.glGetAttribLocation(id, name) }

    fun uniform(name: String) = locations.getOrPut(name) { GLES20.glGetUniformLocation(id, name) }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "Kompilasi shader gagal: ${GLES20.glGetShaderInfoLog(shader)}" }
        return shader
    }
}

/** Data segitiga berindeks: posisi [positionSize] angka diikuti koordinat tekstur u, v. */
class GlMesh(vertices: FloatArray, indices: ShortArray, private val positionSize: Int) {
    private val vertexBuffer: FloatBuffer =
        ByteBuffer.allocateDirect(vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(vertices)
    private val indexBuffer: ShortBuffer =
        ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().put(indices)
    private val indexCount = indices.size
    private var vertexVbo = 0
    private var indexVbo = 0

    /** Mengunggah data ke GPU. Panggil sekali setiap kali konteks OpenGL baru dibuat. */
    fun upload() {
        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        vertexVbo = ids[0]
        indexVbo = ids[1]
        vertexBuffer.position(0)
        indexBuffer.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vertexVbo)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER, vertexBuffer.capacity() * 4, vertexBuffer, GLES20.GL_STATIC_DRAW,
        )
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, indexVbo)
        GLES20.glBufferData(
            GLES20.GL_ELEMENT_ARRAY_BUFFER, indexBuffer.capacity() * 2, indexBuffer, GLES20.GL_STATIC_DRAW,
        )
    }

    fun delete() = GLES20.glDeleteBuffers(2, intArrayOf(vertexVbo, indexVbo), 0)

    fun draw(program: GlProgram) {
        val position = program.attribute("aPosition")
        val uv = program.attribute("aUv")
        val stride = (positionSize + 2) * 4
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vertexVbo)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, indexVbo)
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, positionSize, GLES20.GL_FLOAT, false, stride, 0)
        GLES20.glEnableVertexAttribArray(uv)
        GLES20.glVertexAttribPointer(uv, 2, GLES20.GL_FLOAT, false, stride, positionSize * 4)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, 0)
    }
}
