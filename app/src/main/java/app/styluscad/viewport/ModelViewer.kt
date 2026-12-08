package app.styluscad.viewport

import android.annotation.SuppressLint
import android.view.Choreographer
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceView
import app.styluscad.NativeCore
import com.google.android.filament.Box
import com.google.android.filament.Camera
import com.google.android.filament.Colors
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndexBuffer
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Renderer
import com.google.android.filament.SwapChain
import com.google.android.filament.VertexBuffer
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.DisplayHelper
import com.google.android.filament.android.UiHelper
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.hypot

/**
 * 3D viewport: draws one mesh with Filament and moves the camera with
 * fingers only. The pen is deliberately ignored here - it's for drawing.
 * Create and use on the main thread.
 */
@SuppressLint("ClickableViewAccessibility")
class ModelViewer(private val surfaceView: SurfaceView) {

    private val engine = Engine.create()
    private val renderer = engine.createRenderer()
    private val scene = engine.createScene()
    private val view = engine.createView()
    private val cameraEntity = EntityManager.get().create()
    private val camera = engine.createCamera(cameraEntity)
    private val orbit = OrbitCamera()

    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private val displayHelper = DisplayHelper(surfaceView.context)
    private var swapChain: SwapChain? = null
    private var widthPx = 1
    private var heightPx = 1

    private val material: Material
    private val materialInstance: MaterialInstance
    private val lineMaterial: Material
    private val gridInstance: MaterialInstance
    private val axesInstance: MaterialInstance
    private val edgesInstance: MaterialInstance
    private var edgesEntity = 0
    private var edgeVertices: VertexBuffer? = null
    private var edgeIndices: IndexBuffer? = null
    private val grid = EntityManager.get().create()
    // Declared up here: init builds the grid and axes, so these must exist first.
    private val axes = IntArray(3) { EntityManager.get().create() }
    private var axisVertices: VertexBuffer? = null
    private var axisIndices: IndexBuffer? = null
    private var gridVertices: VertexBuffer? = null
    private var gridIndices: IndexBuffer? = null

    /** Called on the main thread whenever the view direction changes. */
    var onCameraChanged: ((yawDeg: Double, pitchDeg: Double) -> Unit)? = null
    private var reportedYaw = Double.NaN
    private var reportedPitch = Double.NaN
    private val sun = EntityManager.get().create()
    private val indirectLight: IndirectLight
    private var renderable = 0
    private var vertexBuffer: VertexBuffer? = null
    private var indexBuffer: IndexBuffer? = null
    private var bounds: FloatArray? = null
    private var firstFit = true  // refit once when the real view size is known

    private val choreographer = Choreographer.getInstance()
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            choreographer.postFrameCallback(this)
            renderFrame(frameTimeNanos)
        }
    }

    init {
        view.setScene(scene)
        view.setCamera(camera)
        view.setAntiAliasing(View.AntiAliasing.FXAA)

        material = loadMaterial("materials/model.filamat")
        materialInstance = material.createInstance()
        materialInstance.setParameter("roughness", 0.55f)
        // Push faces back a touch so edge lines drawn on them stay visible.
        materialInstance.setPolygonOffset(1f, 1f)
        lineMaterial = loadMaterial("materials/lines.filamat")
        gridInstance = lineMaterial.createInstance()
        axesInstance = lineMaterial.createInstance()
        axesInstance.setParameter("tint", 1f, 1f, 1f, 1f)
        edgesInstance = lineMaterial.createInstance()
        buildGrid(100f, 10f)

        // Soft light from all round plus a sun from above-front, Z up.
        indirectLight = IndirectLight.Builder()
            .irradiance(1, floatArrayOf(1f, 1f, 1f))
            .intensity(30_000f)
            .build(engine)
        scene.setIndirectLight(indirectLight)
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(1f, 1f, 1f)
            .intensity(90_000f)
            .direction(0.35f, 0.6f, -1f)
            .castShadows(false)
            .build(engine, sun)
        scene.addEntity(sun)

        setDarkTheme(true)

        uiHelper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                swapChain?.let { engine.destroySwapChain(it) }
                swapChain = engine.createSwapChain(surface)
                displayHelper.attach(renderer, surfaceView.display)
            }

            override fun onDetachedFromSurface() {
                displayHelper.detach()
                swapChain?.let {
                    engine.destroySwapChain(it)
                    engine.flushAndWait()
                }
                swapChain = null
            }

            override fun onResized(width: Int, height: Int) {
                widthPx = width
                heightPx = height
                view.setViewport(Viewport(0, 0, width, height))
                bounds?.let { if (firstFit) { orbit.fit(it, aspect()); firstFit = false } }
            }
        }
        uiHelper.attachTo(surfaceView)
        surfaceView.setOnTouchListener { _, event -> onTouch(event); true }
        choreographer.postFrameCallback(frameCallback)
    }

    fun setDarkTheme(dark: Boolean) {
        val bg = if (dark) doubleArrayOf(0.063, 0.075, 0.090, 1.0) else doubleArrayOf(0.957, 0.965, 0.973, 1.0)
        renderer.setClearOptions(Renderer.ClearOptions().apply {
            clearColor = bg
            clear = true
        })
        if (dark) {
            materialInstance.setParameter("baseColor", Colors.RgbType.SRGB, 0.62f, 0.68f, 0.75f)
            gridInstance.setParameter("tint", 0.55f, 0.62f, 0.70f, 1f)
            edgesInstance.setParameter("tint", 0.08f, 0.10f, 0.12f, 1f)
        } else {
            materialInstance.setParameter("baseColor", Colors.RgbType.SRGB, 0.55f, 0.60f, 0.66f)
            gridInstance.setParameter("tint", 0.30f, 0.35f, 0.40f, 1f)
            edgesInstance.setParameter("tint", 0.12f, 0.14f, 0.17f, 1f)
        }
    }

    /**
     * Shows a model from the C++ core: 7 floats per vertex (position in mm,
     * orientation quaternion), triangle indices, min/max bounds and edges.
     */
    fun setModel(model: NativeCore.ModelData) {
        val vertices = model.vertices
        val indices = model.indices
        val meshBounds = model.bounds
        clearMesh()
        val vertexCount = vertices.size / 7
        val vb = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(vertexCount)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 28)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 12, 28)
            .build(engine)
        val vData = ByteBuffer.allocateDirect(vertices.size * 4).order(ByteOrder.nativeOrder())
        vData.asFloatBuffer().put(vertices)
        vb.setBufferAt(engine, 0, vData)

        val ib = IndexBuffer.Builder()
            .indexCount(indices.size)
            .bufferType(IndexBuffer.Builder.IndexType.UINT)
            .build(engine)
        val iData = ByteBuffer.allocateDirect(indices.size * 4).order(ByteOrder.nativeOrder())
        iData.asIntBuffer().put(indices)
        ib.setBuffer(engine, iData)

        val b = meshBounds
        renderable = EntityManager.get().create()
        RenderableManager.Builder(1)
            .boundingBox(
                Box(
                    (b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2,
                    (b[3] - b[0]) / 2, (b[4] - b[1]) / 2, (b[5] - b[2]) / 2,
                )
            )
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, indices.size)
            .material(0, materialInstance)
            .castShadows(false)
            .receiveShadows(false)
            .build(engine, renderable)
        scene.addEntity(renderable)

        vertexBuffer = vb
        indexBuffer = ib
        bounds = meshBounds
        setEdges(model.edges)
        resizeGrid(meshBounds)
        orbit.fit(meshBounds, aspect())
    }

    private fun setEdges(segments: FloatArray) {
        val vertexCount = segments.size / 3
        if (vertexCount < 2) return
        val vb = VertexBuffer.Builder()
            .bufferCount(2)
            .vertexCount(vertexCount)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 12)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 1, VertexBuffer.AttributeType.FLOAT4, 0, 16)
            .build(engine)
        vb.setBufferAt(engine, 0, floatBuffer(segments))
        vb.setBufferAt(engine, 1, floatBuffer(FloatArray(vertexCount * 4) { 1f }))
        val ib = IndexBuffer.Builder()
            .indexCount(vertexCount)
            .bufferType(IndexBuffer.Builder.IndexType.UINT)
            .build(engine)
        ib.setBuffer(engine, intBuffer(IntArray(vertexCount) { it }))

        val b = bounds ?: return
        edgesEntity = EntityManager.get().create()
        RenderableManager.Builder(1)
            .boundingBox(
                Box(
                    (b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2,
                    (b[3] - b[0]) / 2 + 1, (b[4] - b[1]) / 2 + 1, (b[5] - b[2]) / 2 + 1,
                )
            )
            .geometry(0, RenderableManager.PrimitiveType.LINES, vb, ib, 0, vertexCount)
            .material(0, edgesInstance)
            .castShadows(false)
            .receiveShadows(false)
            .build(engine, edgesEntity)
        scene.addEntity(edgesEntity)
        edgeVertices = vb
        edgeIndices = ib
    }

    /** Grid sized to the model: about ten major squares across it, round steps. */
    private fun resizeGrid(b: FloatArray) {
        val size = maxOf(b[3] - b[0], b[4] - b[1], b[5] - b[2], 20f) * 1.5f
        val raw = size / 10f
        val magnitude = Math.pow(10.0, Math.floor(Math.log10(raw.toDouble()))).toFloat()
        val step = listOf(1f, 2f, 5f, 10f).map { it * magnitude }.first { it >= raw }
        val extent = maxOf(
            kotlin.math.ceil(size / step) * step,
            kotlin.math.ceil(maxOf(-b[0], -b[1], b[3], b[4], 0f) * 1.2f / step) * step,
        )
        buildGrid(extent, step)
    }

    fun fitView() {
        bounds?.let { orbit.fit(it, aspect()) }
    }

    /** Turns smoothly to a named view (view cube face or home). */
    fun showView(view: StandardView) = orbit.animateTo(view)

    /** View cube arrows. */
    fun stepView(step: ViewStep) = orbit.step(step)

    fun destroy() {
        choreographer.removeFrameCallback(frameCallback)
        uiHelper.detach()
        clearMesh()
        clearGrid()
        clearAxes()
        EntityManager.get().destroy(grid)
        for (e in axes) EntityManager.get().destroy(e)
        engine.destroyMaterialInstance(edgesInstance)
        engine.destroyMaterialInstance(gridInstance)
        engine.destroyMaterialInstance(axesInstance)
        engine.destroyMaterial(lineMaterial)
        engine.destroyEntity(sun)
        EntityManager.get().destroy(sun)
        engine.destroyIndirectLight(indirectLight)
        engine.destroyMaterialInstance(materialInstance)
        engine.destroyMaterial(material)
        engine.destroyCameraComponent(cameraEntity)
        EntityManager.get().destroy(cameraEntity)
        engine.destroyView(view)
        engine.destroyScene(scene)
        engine.destroyRenderer(renderer)
        engine.destroy()
    }

    private fun clearMesh() {
        if (edgesEntity != 0) {
            scene.removeEntity(edgesEntity)
            engine.destroyEntity(edgesEntity)
            EntityManager.get().destroy(edgesEntity)
            edgesEntity = 0
        }
        edgeVertices?.let { engine.destroyVertexBuffer(it) }
        edgeIndices?.let { engine.destroyIndexBuffer(it) }
        edgeVertices = null
        edgeIndices = null
        if (renderable != 0) {
            scene.removeEntity(renderable)
            engine.destroyEntity(renderable)
            EntityManager.get().destroy(renderable)
            renderable = 0
        }
        vertexBuffer?.let { engine.destroyVertexBuffer(it) }
        indexBuffer?.let { engine.destroyIndexBuffer(it) }
        vertexBuffer = null
        indexBuffer = null
    }

    private fun aspect() = widthPx.toDouble() / heightPx.coerceAtLeast(1)

    private fun renderFrame(frameTimeNanos: Long) {
        val chain = swapChain ?: return
        if (!uiHelper.isReadyToRender) return
        orbit.update(frameTimeNanos)
        scaleAxes()
        if (orbit.yawDeg != reportedYaw || orbit.pitchDeg != reportedPitch) {
            reportedYaw = orbit.yawDeg
            reportedPitch = orbit.pitchDeg
            onCameraChanged?.invoke(reportedYaw, reportedPitch)
        }
        camera.setProjection(orbit.fovDeg, aspect(), 0.5, 20_000.0, Camera.Fov.VERTICAL)
        val e = orbit.eye()
        val u = orbit.up()
        camera.lookAt(e[0], e[1], e[2], orbit.targetX, orbit.targetY, orbit.targetZ, u[0], u[1], u[2])
        if (renderer.beginFrame(chain, frameTimeNanos)) {
            renderer.render(view)
            renderer.endFrame()
        }
    }

    private fun clearGrid() {
        scene.removeEntity(grid)
        engine.destroyEntity(grid) // removes the renderable component, keeps the entity id
        gridVertices?.let { engine.destroyVertexBuffer(it) }
        gridIndices?.let { engine.destroyIndexBuffer(it) }
        gridVertices = null
        gridIndices = null
    }

    /**
     * Ground grid on the XY plane (every 5th line stronger) plus the axes:
     * X red, Y green, Z blue. Negative halves are dimmer.
     */
    private fun buildGrid(extent: Float, step: Float) {
        clearGrid()
        val z = -0.0002f * extent // just under the ground so the part's base wins
        val positions = ArrayList<Float>()
        val colors = ArrayList<Float>()
        fun line(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
                 r: Float, g: Float, b: Float, a: Float) {
            positions += listOf(x0, y0, z0, x1, y1, z1)
            repeat(2) { colors += listOf(r * a, g * a, b * a, a) } // premultiplied
        }

        val count = (extent / step).toInt()
        for (i in -count..count) {
            if (i == 0) continue // the axes take these lines
            val v = i * step
            val a = if (i % 5 == 0) 0.55f else 0.25f
            line(-extent, v, z, extent, v, z, 1f, 1f, 1f, a)
            line(v, -extent, z, v, extent, z, 1f, 1f, 1f, a)
        }
        val gridLineVertices = positions.size / 3

        // Negative halves as thin lines; positive halves are the thick bars below.
        line(-extent, 0f, z, 0f, 0f, z, 1.0f, 0.25f, 0.25f, 0.5f)      // -X
        line(0f, -extent, z, 0f, 0f, z, 0.20f, 0.90f, 0.30f, 0.5f)     // -Y
        val vertexCount = positions.size / 3

        val vb = VertexBuffer.Builder()
            .bufferCount(2)
            .vertexCount(vertexCount)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 12)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 1, VertexBuffer.AttributeType.FLOAT4, 0, 16)
            .build(engine)
        vb.setBufferAt(engine, 0, floatBuffer(positions.toFloatArray()))
        vb.setBufferAt(engine, 1, floatBuffer(colors.toFloatArray()))

        val ib = IndexBuffer.Builder()
            .indexCount(vertexCount)
            .bufferType(IndexBuffer.Builder.IndexType.UINT)
            .build(engine)
        ib.setBuffer(engine, intBuffer(IntArray(vertexCount) { it }))

        RenderableManager.Builder(2)
            .boundingBox(Box(0f, 0f, extent / 4, extent, extent, extent / 4))
            .geometry(0, RenderableManager.PrimitiveType.LINES, vb, ib, 0, gridLineVertices)
            .material(0, gridInstance)
            .geometry(1, RenderableManager.PrimitiveType.LINES, vb, ib, gridLineVertices, vertexCount - gridLineVertices)
            .material(1, axesInstance)
            .castShadows(false)
            .receiveShadows(false)
            .build(engine, grid)
        scene.addEntity(grid)
        gridVertices = vb
        gridIndices = ib
        buildAxes(extent)
    }

    // ---- Thick axes: thin boxes whose thickness follows the zoom ----


    private fun clearAxes() {
        for (e in axes) {
            scene.removeEntity(e)
            engine.transformManager.destroy(e)
            engine.destroyEntity(e)
        }
        axisVertices?.let { engine.destroyVertexBuffer(it) }
        axisIndices?.let { engine.destroyIndexBuffer(it) }
        axisVertices = null
        axisIndices = null
    }

    /**
     * X, Y and Z from the origin as bright bars (Z half as long). Each is a
     * box 1 mm thick; scaleAxes() resizes the thickness every frame so they
     * stay about 3 pixels wide at any zoom.
     */
    private fun buildAxes(extent: Float) {
        clearAxes()
        val colors = listOf(
            floatArrayOf(1.0f, 0.25f, 0.25f), // X red
            floatArrayOf(0.20f, 0.90f, 0.30f), // Y green
            floatArrayOf(0.25f, 0.55f, 1.0f),  // Z blue
        )
        val lengths = floatArrayOf(extent, extent, extent * 0.5f)
        val positions = ArrayList<Float>()
        val vColors = ArrayList<Float>()
        val indices = ArrayList<Int>()
        for (axis in 0..2) {
            val base = positions.size / 3
            // 8 corners: along the axis 0..length, across -0.5..0.5.
            for (i in 0..7) {
                val along = if (i and 1 == 0) 0f else lengths[axis]
                val a = if (i and 2 == 0) -0.5f else 0.5f
                val b = if (i and 4 == 0) -0.5f else 0.5f
                val p = when (axis) {
                    0 -> floatArrayOf(along, a, b)
                    1 -> floatArrayOf(a, along, b)
                    else -> floatArrayOf(a, b, along)
                }
                positions += p.toList()
                vColors += listOf(colors[axis][0], colors[axis][1], colors[axis][2], 1f)
            }
            // 12 triangles (unlit, so winding only matters for culling - off below).
            val quads = listOf(
                intArrayOf(0, 1, 3, 2), intArrayOf(4, 5, 7, 6), intArrayOf(0, 1, 5, 4),
                intArrayOf(2, 3, 7, 6), intArrayOf(0, 2, 6, 4), intArrayOf(1, 3, 7, 5),
            )
            for (q in quads) {
                indices += listOf(base + q[0], base + q[1], base + q[2], base + q[0], base + q[2], base + q[3])
            }
        }
        val vertexCount = positions.size / 3
        val vb = VertexBuffer.Builder()
            .bufferCount(2)
            .vertexCount(vertexCount)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 12)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 1, VertexBuffer.AttributeType.FLOAT4, 0, 16)
            .build(engine)
        vb.setBufferAt(engine, 0, floatBuffer(positions.toFloatArray()))
        vb.setBufferAt(engine, 1, floatBuffer(vColors.toFloatArray()))
        val ib = IndexBuffer.Builder()
            .indexCount(indices.size)
            .bufferType(IndexBuffer.Builder.IndexType.UINT)
            .build(engine)
        ib.setBuffer(engine, intBuffer(indices.toIntArray()))

        for (axis in 0..2) {
            RenderableManager.Builder(1)
                .boundingBox(Box(0f, 0f, 0f, extent * 2, extent * 2, extent * 2))
                .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, axis * 36, 36)
                .material(0, axesInstance)
                .culling(false)
                .castShadows(false)
                .receiveShadows(false)
                .build(engine, axes[axis])
            engine.transformManager.create(axes[axis])
            scene.addEntity(axes[axis])
        }
        axisVertices = vb
        axisIndices = ib
        scaleAxes()
    }

    /** Keeps the axis bars about 3.5 pixels thick at the current zoom. */
    private fun scaleAxes() {
        val tm = engine.transformManager
        val mmPerPx = 2 * orbit.distance * kotlin.math.tan(orbit.fovDeg * Math.PI / 360) / heightPx.coerceAtLeast(1)
        val t = (3.5 * mmPerPx).toFloat()
        val scales = arrayOf(floatArrayOf(1f, t, t), floatArrayOf(t, 1f, t), floatArrayOf(t, t, 1f))
        for (axis in 0..2) {
            val inst = tm.getInstance(axes[axis])
            if (inst == 0) continue
            val s = scales[axis]
            // Column-major 4x4: a plain scale.
            tm.setTransform(inst, floatArrayOf(
                s[0], 0f, 0f, 0f,
                0f, s[1], 0f, 0f,
                0f, 0f, s[2], 0f,
                0f, 0f, 0f, 1f,
            ))
        }
    }

    private fun intBuffer(values: IntArray): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder())
        buffer.asIntBuffer().put(values)
        return buffer
    }

    private fun floatBuffer(values: FloatArray): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder())
        buffer.asFloatBuffer().put(values)
        return buffer
    }

    private fun loadMaterial(assetPath: String): Material {
        val bytes = surfaceView.context.assets.open(assetPath).use { it.readBytes() }
        val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
        buffer.put(bytes).flip()
        return Material.Builder().payload(buffer, buffer.remaining()).build(engine)
    }

    // ---- Touch: fingers move the camera, the pen is left for drawing ----

    private var lastX = 0f
    private var lastY = 0f
    private var lastSpan = 0f
    private var lastPointers = 0
    private var lastTapTime = 0L

    private fun onTouch(event: MotionEvent) {
        if ((0 until event.pointerCount).any { event.getToolType(it) == MotionEvent.TOOL_TYPE_STYLUS }) return

        val n = event.pointerCount
        var cx = 0f; var cy = 0f
        for (i in 0 until n) { cx += event.getX(i); cy += event.getY(i) }
        cx /= n; cy /= n
        val span = if (n >= 2) hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1)) else 0f

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Two taps within 300 ms: fit the model to the screen.
                if (event.eventTime - lastTapTime < 300) fitView()
                lastTapTime = event.eventTime
            }
            MotionEvent.ACTION_MOVE -> if (n == lastPointers) {
                if (n == 1) {
                    orbit.orbit(cx - lastX, cy - lastY)
                } else if (n >= 2) {
                    if (lastSpan > 0f && span > 0f) orbit.zoom(span / lastSpan)
                    orbit.pan(cx - lastX, cy - lastY, heightPx)
                }
            }
        }
        // Re-anchor whenever the number of fingers changes, so nothing jumps.
        lastX = cx; lastY = cy; lastSpan = span
        lastPointers = if (event.actionMasked == MotionEvent.ACTION_UP ||
            event.actionMasked == MotionEvent.ACTION_POINTER_UP) n - 1 else n
        if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) lastPointers = -1
    }
}
