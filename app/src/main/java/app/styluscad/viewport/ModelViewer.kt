package app.styluscad.viewport

import android.annotation.SuppressLint
import android.view.Choreographer
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceView
import app.styluscad.NativeCore
import com.google.android.filament.Box
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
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
import com.google.android.filament.ToneMapper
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

    private val colorGrading: ColorGrading
    private val material: Material
    private val materialInstance: MaterialInstance
    private val toolMaterial: Material
    private val toolInstance: MaterialInstance
    private val overhangInstance: MaterialInstance
    private val supportInstance: MaterialInstance
    private var overhangMesh: Triple<Int, VertexBuffer, IndexBuffer>? = null
    private var supportMesh: Triple<Int, VertexBuffer, IndexBuffer>? = null
    private var toolEntity = 0
    private var toolVertices: VertexBuffer? = null
    private var toolIndices: IndexBuffer? = null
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
    private val originBall = EntityManager.get().create()
    private var ballVertices: VertexBuffer? = null
    private var ballIndices: IndexBuffer? = null
    private lateinit var ballInstance: MaterialInstance
    private var gridVertices: VertexBuffer? = null
    private var gridIndices: IndexBuffer? = null

    /** Called on the main thread whenever the camera or view size changes. */
    var onCameraChanged: ((CameraState) -> Unit)? = null
    private var reportedCamera: CameraState? = null

    /**
     * Drawing input for the sketcher: (MotionEvent action, x, y) in view
     * pixels. When set, the pen draws instead of being ignored, and with
     * [fingerDraws] one finger draws too (two fingers still pan and zoom).
     */
    var drawInput: ((action: Int, x: Float, y: Float) -> Unit)? = null
    /** The pen hovering over the screen (x, y), or null when it leaves. */
    var hoverInput: ((x: Float?, y: Float?) -> Unit)? = null
    /** The pen's side button was pressed (hovering or touching). */
    var onStylusButton: (() -> Unit)? = null
    private var stylusDown = false

    /** Fires [onStylusButton] once per press of the pen's side button. */
    private fun checkStylusButton(event: MotionEvent) {
        val down = event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0
        if (down && !stylusDown) onStylusButton?.invoke()
        stylusDown = down
    }
    /** Called after each model is set, with its triangle count (to offer a coarse mesh for big models). */
    var onModelSet: ((Int) -> Unit)? = null

    // A coarse copy of a big model, shown instead while orbiting; edges hide then too.
    private var coarseEntity = 0
    private var coarseVb: VertexBuffer? = null
    private var coarseIb: IndexBuffer? = null
    private var moving = false
    var fingerDraws = false
    private var fingerDrawing = false

    /**
     * Picking: a quick tap (pen, or one finger that hardly moved) at view
     * pixels x, y. Only used while nothing is drawing.
     */
    var tapInput: ((x: Float, y: Float) -> Unit)? = null
    private var tapDownX = 0f
    private var tapDownY = 0f
    private var tapDownTime = 0L
    private var tapCandidate = false
    private val sun = EntityManager.get().create()
    private val indirectLight: IndirectLight
    private var renderable = 0
    private var vertexBuffer: VertexBuffer? = null
    private var indexBuffer: IndexBuffer? = null
    private var bounds: FloatArray? = null
    private var firstFit = true  // refit once when the real view size is known

    private val choreographer = Choreographer.getInstance()
    // Frames are drawn only when something changes (or while the view animates),
    // so a still model costs no battery or heat.
    private var framePosted = false
    private var pendingFrames = 0
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            framePosted = false
            val animating = renderFrame(frameTimeNanos)
            if (pendingFrames > 0) pendingFrames--
            if (animating || pendingFrames > 0) {
                framePosted = true
                choreographer.postFrameCallback(this)
            }
        }
    }

    /** Draws a few frames soon: call after anything on screen changes. */
    fun requestRender() {
        pendingFrames = 3
        if (!framePosted) {
            framePosted = true
            choreographer.postFrameCallback(frameCallback)
        }
    }

    init {
        view.setScene(scene)
        view.setCamera(camera)
        view.setAntiAliasing(View.AntiAliasing.FXAA)
        // CAD wants true colours: no film-style tone mapping that bleaches
        // saturated colours (the axes) towards white.
        colorGrading = ColorGrading.Builder().toneMapper(ToneMapper.Linear()).build(engine)
        view.setColorGrading(colorGrading)

        material = loadMaterial("materials/model.filamat")
        materialInstance = material.createInstance()
        materialInstance.setParameter("roughness", 0.55f)
        // Push faces back a touch so edge lines drawn on them stay visible.
        materialInstance.setPolygonOffset(1f, 1f)
        toolMaterial = loadMaterial("materials/tool.filamat")
        toolInstance = toolMaterial.createInstance()
        // Orange, see-through (premultiplied: linear orange x 0.45 alpha).
        toolInstance.setParameter("color", 0.45f, 0.118f, 0.006f, 0.45f)
        // Print view: overhangs see-through red, support fins solid amber.
        overhangInstance = toolMaterial.createInstance()
        overhangInstance.setParameter("color", 0.55f, 0.02f, 0.02f, 0.55f)
        supportInstance = material.createInstance()
        supportInstance.setParameter("baseColor", Colors.RgbType.SRGB, 0.95f, 0.70f, 0.25f)
        supportInstance.setParameter("roughness", 0.6f)
        lineMaterial = loadMaterial("materials/lines.filamat")
        gridInstance = lineMaterial.createInstance()
        axesInstance = lineMaterial.createInstance()
        axesInstance.setParameter("tint", 1f, 1f, 1f, 1f)
        edgesInstance = lineMaterial.createInstance()
        ballInstance = material.createInstance()
        ballInstance.setParameter("baseColor", Colors.RgbType.SRGB, 0.92f, 0.93f, 0.95f)
        ballInstance.setParameter("roughness", 0.35f)
        buildOriginBall()
        buildGrid(100f, 10f)

        // Soft light from all round plus a sun from above-front, Z up.
        indirectLight = IndirectLight.Builder()
            .irradiance(1, floatArrayOf(1f, 1f, 1f))
            .intensity(24_000f)
            .build(engine)
        scene.setIndirectLight(indirectLight)
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(1f, 1f, 1f)
            .intensity(70_000f)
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
                requestRender()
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
                requestRender()
            }
        }
        uiHelper.attachTo(surfaceView)
        surfaceView.setOnTouchListener { _, event -> checkStylusButton(event); onTouch(event); true }
        surfaceView.setOnGenericMotionListener { _, event ->
            checkStylusButton(event)
            // Mouse wheel: zoom.
            if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
                val v = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                if (v != 0f) { orbit.zoom(Math.pow(1.15, v.toDouble()).toFloat()); requestRender() }
                return@setOnGenericMotionListener true
            }
            val hover = hoverInput
            when {
                hover == null -> false
                event.actionMasked == MotionEvent.ACTION_HOVER_MOVE || event.actionMasked == MotionEvent.ACTION_HOVER_ENTER -> {
                    hover(event.x, event.y); true
                }
                event.actionMasked == MotionEvent.ACTION_HOVER_EXIT -> { hover(null, null); true }
                else -> false
            }
        }
        requestRender()
    }

    fun setDarkTheme(dark: Boolean) {
        requestRender()
        // Light theme: one calm, flat light blue behind the grid.
        val bg = if (dark) doubleArrayOf(0.063, 0.075, 0.090, 1.0) else doubleArrayOf(0.863, 0.910, 0.957, 1.0)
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
            gridInstance.setParameter("tint", 0.22f, 0.32f, 0.46f, 1f)
            edgesInstance.setParameter("tint", 0.12f, 0.14f, 0.17f, 1f)
        }
    }

    /**
     * Shows a model from the C++ core: 7 floats per vertex (position in mm,
     * orientation quaternion), triangle indices, min/max bounds and edges.
     */
    fun setModel(model: NativeCore.ModelData, fit: Boolean = true) {
        requestRender()
        if (model.indices.isEmpty()) {
            // Nothing to show (empty design).
            clearMesh()
            bounds = null
            buildGrid(100f, 10f)
            return
        }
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
        if (fit) orbit.fit(meshBounds, aspect())
        onModelSet?.invoke(indices.size / 3)
    }

    /** A coarse mesh of the current model for orbiting (same layout as setModel). */
    fun setCoarse(vertices: FloatArray, indices: IntArray) {
        requestRender()
        clearCoarse()
        if (indices.isEmpty() || renderable == 0) return
        val vb = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(vertices.size / 7)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 28)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 12, 28)
            .build(engine)
        vb.setBufferAt(engine, 0, floatBuffer(vertices))
        val ib = IndexBuffer.Builder().indexCount(indices.size).bufferType(IndexBuffer.Builder.IndexType.UINT).build(engine)
        ib.setBuffer(engine, intBuffer(indices))
        val b = bounds ?: return
        coarseEntity = EntityManager.get().create()
        RenderableManager.Builder(1)
            .boundingBox(Box((b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2, (b[3] - b[0]) / 2, (b[4] - b[1]) / 2, (b[5] - b[2]) / 2))
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, indices.size)
            .material(0, materialInstance)
            .castShadows(false).receiveShadows(false)
            .build(engine, coarseEntity)
        coarseVb = vb
        coarseIb = ib
        if (moving) { scene.removeEntity(renderable); scene.addEntity(coarseEntity) }
    }

    private fun clearCoarse() {
        if (coarseEntity != 0) {
            scene.removeEntity(coarseEntity)
            engine.destroyEntity(coarseEntity)
            EntityManager.get().destroy(coarseEntity)
            coarseEntity = 0
        }
        coarseVb?.let { engine.destroyVertexBuffer(it) }
        coarseIb?.let { engine.destroyIndexBuffer(it) }
        coarseVb = null
        coarseIb = null
    }

    /** While the view moves: coarse mesh (if any) and no edge lines, for a smooth orbit. */
    private fun setMoving(on: Boolean) {
        if (on == moving) return
        requestRender()
        moving = on
        if (on) {
            if (edgesEntity != 0) scene.removeEntity(edgesEntity)
            if (coarseEntity != 0 && renderable != 0) { scene.removeEntity(renderable); scene.addEntity(coarseEntity) }
        } else {
            if (edgesEntity != 0) scene.addEntity(edgesEntity)
            if (coarseEntity != 0 && renderable != 0) { scene.removeEntity(coarseEntity); scene.addEntity(renderable) }
        }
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

    /**
     * Shows a see-through orange body (the Cut tool) over the model, or
     * removes it when the arrays are empty.
     */
    fun setCutTool(vertices: FloatArray, indices: IntArray) {
        requestRender()
        clearCutTool()
        if (indices.isEmpty()) return
        val vertexCount = vertices.size / 7
        val vb = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(vertexCount)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 28)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 12, 28)
            .build(engine)
        vb.setBufferAt(engine, 0, floatBuffer(vertices))
        val ib = IndexBuffer.Builder()
            .indexCount(indices.size)
            .bufferType(IndexBuffer.Builder.IndexType.UINT)
            .build(engine)
        ib.setBuffer(engine, intBuffer(indices))
        toolEntity = EntityManager.get().create()
        RenderableManager.Builder(1)
            .boundingBox(Box(0f, 0f, 0f, 10_000f, 10_000f, 10_000f))
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, indices.size)
            .material(0, toolInstance)
            .culling(false)
            .castShadows(false)
            .receiveShadows(false)
            .build(engine, toolEntity)
        scene.addEntity(toolEntity)
        toolVertices = vb
        toolIndices = ib
    }

    fun clearCutTool() {
        requestRender()
        if (toolEntity != 0) {
            scene.removeEntity(toolEntity)
            engine.destroyEntity(toolEntity)
            EntityManager.get().destroy(toolEntity)
            toolEntity = 0
        }
        toolVertices?.let { engine.destroyVertexBuffer(it) }
        toolIndices?.let { engine.destroyIndexBuffer(it) }
        toolVertices = null
        toolIndices = null
    }

    /** A mesh (7 floats per vertex) drawn with [mat]; replaces [old]. */
    private fun extraMesh(old: Triple<Int, VertexBuffer, IndexBuffer>?, vertices: FloatArray, indices: IntArray, mat: MaterialInstance):
        Triple<Int, VertexBuffer, IndexBuffer>? {
        dropMesh(old)
        if (indices.isEmpty()) return null
        val vb = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(vertices.size / 7)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 28)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 12, 28)
            .build(engine)
        vb.setBufferAt(engine, 0, floatBuffer(vertices))
        val ib = IndexBuffer.Builder().indexCount(indices.size).bufferType(IndexBuffer.Builder.IndexType.UINT).build(engine)
        ib.setBuffer(engine, intBuffer(indices))
        val e = EntityManager.get().create()
        RenderableManager.Builder(1)
            .boundingBox(Box(0f, 0f, 0f, 10_000f, 10_000f, 10_000f))
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, indices.size)
            .material(0, mat)
            .culling(false)
            .castShadows(false)
            .receiveShadows(false)
            .build(engine, e)
        scene.addEntity(e)
        return Triple(e, vb, ib)
    }

    private fun dropMesh(m: Triple<Int, VertexBuffer, IndexBuffer>?) {
        m ?: return
        scene.removeEntity(m.first)
        engine.destroyEntity(m.first)
        EntityManager.get().destroy(m.first)
        engine.destroyVertexBuffer(m.second)
        engine.destroyIndexBuffer(m.third)
    }

    /** Print view: red overhang areas (empty arrays remove them). */
    fun setOverhangs(vertices: FloatArray, indices: IntArray) {
        overhangMesh = extraMesh(overhangMesh, vertices, indices, overhangInstance)
        requestRender()
    }

    /** Print view: support fins. */
    fun setSupports(vertices: FloatArray, indices: IntArray) {
        supportMesh = extraMesh(supportMesh, vertices, indices, supportInstance)
        requestRender()
    }

    fun clearPrintMeshes() {
        requestRender()
        dropMesh(overhangMesh); overhangMesh = null
        dropMesh(supportMesh); supportMesh = null
    }

    /** Empty workspace: removes the model, grid back to its default size. */
    fun clearModel() {
        requestRender()
        clearMesh()
        bounds = null
        buildGrid(100f, 10f)
        orbit.fit(floatArrayOf(-20f, -20f, 0f, 60f, 60f, 20f), aspect())
    }

    fun fitView() {
        bounds?.let { orbit.fit(it, aspect()) }
        requestRender()
    }

    /** Turns smoothly to a named view (navigator axis end, Views menu or home). */
    fun showView(view: StandardView) { orbit.animateTo(view); requestRender() }

    /** Turns the view 90° in a direction (Views menu). */
    fun stepView(step: ViewStep) { orbit.step(step); requestRender() }

    /** Orbits by a drag on the view navigator, in pixels. */
    fun orbitBy(dx: Float, dy: Float) { orbit.orbit(dx, dy); requestRender() }

    /** Looks straight at a face whose outward normal (world) is given. */
    fun lookFrom(normal: DoubleArray) { orbit.lookFrom(normal[0], normal[1], normal[2]); requestRender() }

    fun destroy() {
        choreographer.removeFrameCallback(frameCallback)
        uiHelper.detach()
        clearMesh()
        clearCutTool()
        clearPrintMeshes()
        engine.destroyMaterialInstance(overhangInstance)
        engine.destroyMaterialInstance(supportInstance)
        engine.destroyMaterialInstance(toolInstance)
        engine.destroyMaterial(toolMaterial)
        clearGrid()
        clearAxes()
        EntityManager.get().destroy(grid)
        for (e in axes) EntityManager.get().destroy(e)
        scene.removeEntity(originBall)
        engine.transformManager.destroy(originBall)
        engine.destroyEntity(originBall)
        EntityManager.get().destroy(originBall)
        ballVertices?.let { engine.destroyVertexBuffer(it) }
        ballIndices?.let { engine.destroyIndexBuffer(it) }
        engine.destroyMaterialInstance(ballInstance)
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
        engine.destroyColorGrading(colorGrading)
        engine.destroyScene(scene)
        engine.destroyRenderer(renderer)
        engine.destroy()
    }

    private fun clearMesh() {
        clearCoarse()
        moving = false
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

    /** Draws one frame. Returns true while the view is still animating. */
    private fun renderFrame(frameTimeNanos: Long): Boolean {
        val chain = swapChain ?: return false
        if (!uiHelper.isReadyToRender) return false
        val animating = orbit.update(frameTimeNanos)
        scaleAxes()
        val state = CameraState(
            eye = orbit.eye(),
            target = doubleArrayOf(orbit.targetX, orbit.targetY, orbit.targetZ),
            up = orbit.up(),
            fovDeg = orbit.fovDeg,
            widthPx = widthPx,
            heightPx = heightPx,
            yawDeg = orbit.yawDeg,
            pitchDeg = orbit.pitchDeg,
        )
        if (state != reportedCamera) {
            reportedCamera = state
            onCameraChanged?.invoke(state)
        }
        camera.setProjection(orbit.fovDeg, aspect(), 0.5, 20_000.0, Camera.Fov.VERTICAL)
        val e = state.eye
        val u = state.up
        camera.lookAt(e[0], e[1], e[2], orbit.targetX, orbit.targetY, orbit.targetZ, u[0], u[1], u[2])
        if (renderer.beginFrame(chain, frameTimeNanos)) {
            renderer.render(view)
            renderer.endFrame()
        }
        return animating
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
        val x = linear(AXIS_X); val y = linear(AXIS_Y)
        line(-extent, 0f, z, 0f, 0f, z, x[0], x[1], x[2], 0.55f)      // -X
        line(0f, -extent, z, 0f, 0f, z, y[0], y[1], y[2], 0.55f)      // -Y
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
        val colors = listOf(AXIS_X, AXIS_Y, AXIS_Z).map { linear(it) }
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

    /** Unit sphere (lit, light grey) marking the origin; scaled every frame. */
    private fun buildOriginBall() {
        val rings = 12
        val segments = 24
        val data = ArrayList<Float>()
        for (r in 0..rings) {
            val phi = Math.PI * r / rings - Math.PI / 2 // -90..90 degrees
            for (sgm in 0..segments) {
                val theta = 2 * Math.PI * sgm / segments
                val nx = (kotlin.math.cos(phi) * kotlin.math.cos(theta)).toFloat()
                val ny = (kotlin.math.cos(phi) * kotlin.math.sin(theta)).toFloat()
                val nz = kotlin.math.sin(phi).toFloat()
                data += listOf(nx, ny, nz)
                data += normalToQuaternion(nx, ny, nz).toList()
            }
        }
        val indices = ArrayList<Int>()
        val row = segments + 1
        for (r in 0 until rings) for (sgm in 0 until segments) {
            val a = r * row + sgm; val b = a + row
            indices += listOf(a, a + 1, b + 1, a, b + 1, b) // counter-clockwise from outside
        }
        val vertexCount = data.size / 7
        val vb = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(vertexCount)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 28)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 12, 28)
            .build(engine)
        vb.setBufferAt(engine, 0, floatBuffer(data.toFloatArray()))
        val ib = IndexBuffer.Builder()
            .indexCount(indices.size)
            .bufferType(IndexBuffer.Builder.IndexType.UINT)
            .build(engine)
        ib.setBuffer(engine, intBuffer(indices.toIntArray()))
        RenderableManager.Builder(1)
            .boundingBox(Box(0f, 0f, 0f, 1f, 1f, 1f))
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, indices.size)
            .material(0, ballInstance)
            .culling(false) // its scale changes every frame; never cull it away
            .castShadows(false)
            .receiveShadows(false)
            .build(engine, originBall)
        engine.transformManager.create(originBall)
        scene.addEntity(originBall)
        ballVertices = vb
        ballIndices = ib
    }

    /** Keeps the axis bars about 3.5 pixels thick at the current zoom. */
    private fun scaleAxes() {
        val tm = engine.transformManager
        val mmPerPx = 2 * orbit.distance * kotlin.math.tan(orbit.fovDeg * Math.PI / 360) / heightPx.coerceAtLeast(1)
        val t = (3.5 * mmPerPx).toFloat()
        // Origin ball: about 7 pixels across.
        val r = (3.5 * mmPerPx).toFloat()
        tm.getInstance(originBall).takeIf { it != 0 }?.let {
            tm.setTransform(it, floatArrayOf(r, 0f, 0f, 0f, 0f, r, 0f, 0f, 0f, 0f, r, 0f, 0f, 0f, 0f, 1f))
        }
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

    /** A tap is down and up within 350 ms, moving less than 12 px, with one pointer. */
    private fun trackTap(event: MotionEvent) {
        val tap = tapInput ?: return
        if (drawInput != null) return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tapDownX = event.x; tapDownY = event.y; tapDownTime = event.eventTime; tapCandidate = true
            }
            MotionEvent.ACTION_POINTER_DOWN -> tapCandidate = false
            MotionEvent.ACTION_MOVE -> if (hypot(event.x - tapDownX, event.y - tapDownY) > 12f) tapCandidate = false
            MotionEvent.ACTION_UP -> {
                if (tapCandidate && event.eventTime - tapDownTime < 350) tap(event.x, event.y)
                tapCandidate = false
            }
        }
    }

    // ---- Touch: fingers move the camera, the pen is left for drawing ----

    private var lastX = 0f
    private var lastY = 0f
    private var lastSpan = 0f
    private var lastPointers = 0
    private var lastTapTime = 0L

    private var mouseX = 0f
    private var mouseY = 0f

    /**
     * Mouse: left button draws and taps like the pen (or turns the view when
     * nothing is being drawn), right button turns the view, middle button pans.
     */
    private fun onMouse(event: MotionEvent): Boolean {
        if (event.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE) return false
        val buttons = event.buttonState
        val middle = buttons and MotionEvent.BUTTON_TERTIARY != 0
        val right = buttons and MotionEvent.BUTTON_SECONDARY != 0
        val draw = drawInput
        if (!middle && !right && draw != null) {
            draw(event.actionMasked, event.x, event.y)
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { mouseX = event.x; mouseY = event.y }
            MotionEvent.ACTION_MOVE -> {
                setMoving(true)
                if (middle) orbit.pan(event.x - mouseX, event.y - mouseY, heightPx) else orbit.orbit(event.x - mouseX, event.y - mouseY)
                mouseX = event.x; mouseY = event.y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> setMoving(false)
        }
        return middle || right
    }

    private fun onTouch(event: MotionEvent) {
        requestRender()
        if (onMouse(event)) return
        trackTap(event)
        val stylus = (0 until event.pointerCount).any { event.getToolType(it) == MotionEvent.TOOL_TYPE_STYLUS }
        val draw = drawInput
        if (stylus) {
            // The pen never moves the camera; it draws when a sketch is open.
            draw?.invoke(event.actionMasked, event.getX(0), event.getY(0))
            return
        }
        if (draw != null && fingerDraws) {
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN) fingerDrawing = true
            if (fingerDrawing && event.pointerCount > 1) {
                // A second finger: stop drawing and pan/zoom instead.
                draw(MotionEvent.ACTION_CANCEL, event.getX(0), event.getY(0))
                fingerDrawing = false
                lastPointers = -1
            }
            if (fingerDrawing) {
                draw(action, event.getX(0), event.getY(0))
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) fingerDrawing = false
                return
            }
            if (action == MotionEvent.ACTION_UP) return
        }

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
                if (hypot(cx - lastX, cy - lastY) > 0.5f || (lastSpan > 0f && kotlin.math.abs(span - lastSpan) > 0.5f)) setMoving(true)
                if (n == 1) {
                    orbit.orbit(cx - lastX, cy - lastY)
                } else if (n >= 2) {
                    if (lastSpan > 0f && span > 0f) orbit.zoom(span / lastSpan)
                    orbit.pan(cx - lastX, cy - lastY, heightPx)
                }
            }
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) setMoving(false)
        // Re-anchor whenever the number of fingers changes, so nothing jumps.
        lastX = cx; lastY = cy; lastSpan = span
        lastPointers = if (event.actionMasked == MotionEvent.ACTION_UP ||
            event.actionMasked == MotionEvent.ACTION_POINTER_UP) n - 1 else n
        if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) lastPointers = -1
    }

    companion object {
        // Axis colours (sRGB): bright and fully saturated.
        private val AXIS_X = floatArrayOf(1.00f, 0.23f, 0.23f)
        private val AXIS_Y = floatArrayOf(0.18f, 0.88f, 0.35f)
        private val AXIS_Z = floatArrayOf(0.24f, 0.55f, 1.00f)

        /** sRGB 0..1 to linear light, which unlit materials expect. */
        private fun linear(c: FloatArray) = FloatArray(3) { i ->
            val v = c[i]
            if (v <= 0.04045f) v / 12.92f else Math.pow(((v + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
        }

        /** Same as the C++ core's normalToQuaternion: rotation taking +Z to n. */
        private fun normalToQuaternion(nx: Float, ny: Float, nz: Float): FloatArray {
            val n = doubleArrayOf(nx.toDouble(), ny.toDouble(), nz.toDouble())
            val up = if (kotlin.math.abs(n[2]) < 0.999) doubleArrayOf(0.0, 0.0, 1.0) else doubleArrayOf(1.0, 0.0, 0.0)
            fun cross(a: DoubleArray, b: DoubleArray) =
                doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
            fun norm(a: DoubleArray): DoubleArray {
                val l = kotlin.math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]); return doubleArrayOf(a[0] / l, a[1] / l, a[2] / l)
            }
            val t = norm(cross(up, n)); val b = norm(cross(n, t))
            val m00 = t[0]; val m01 = b[0]; val m02 = n[0]
            val m10 = t[1]; val m11 = b[1]; val m12 = n[1]
            val m20 = t[2]; val m21 = b[2]; val m22 = n[2]
            var x: Double; var y: Double; var z: Double; var w: Double
            val trace = m00 + m11 + m22
            if (trace > 0) {
                val s = kotlin.math.sqrt(trace + 1) * 2; w = 0.25 * s; x = (m21 - m12) / s; y = (m02 - m20) / s; z = (m10 - m01) / s
            } else if (m00 > m11 && m00 > m22) {
                val s = kotlin.math.sqrt(1 + m00 - m11 - m22) * 2; w = (m21 - m12) / s; x = 0.25 * s; y = (m01 + m10) / s; z = (m02 + m20) / s
            } else if (m11 > m22) {
                val s = kotlin.math.sqrt(1 + m11 - m00 - m22) * 2; w = (m02 - m20) / s; x = (m01 + m10) / s; y = 0.25 * s; z = (m12 + m21) / s
            } else {
                val s = kotlin.math.sqrt(1 + m22 - m00 - m11) * 2; w = (m10 - m01) / s; x = (m02 + m20) / s; y = (m12 + m21) / s; z = 0.25 * s
            }
            if (w < 0) { x = -x; y = -y; z = -z; w = -w }
            val bias = 1.0 / 32767.0
            if (w < bias) { val f = kotlin.math.sqrt(1 - bias * bias); x *= f; y *= f; z *= f; w = bias }
            return floatArrayOf(x.toFloat(), y.toFloat(), z.toFloat(), w.toFloat())
        }
    }
}
