package app.styluscad.viewport

import android.annotation.SuppressLint
import android.view.Choreographer
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceView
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
        val bg = if (dark) floatArrayOf(0.063f, 0.075f, 0.090f, 1f) else floatArrayOf(0.957f, 0.965f, 0.973f, 1f)
        renderer.setClearOptions(Renderer.ClearOptions().apply {
            clearColor = bg
            clear = true
        })
        if (dark) {
            materialInstance.setParameter("baseColor", Colors.RgbType.SRGB, 0.62f, 0.68f, 0.75f)
        } else {
            materialInstance.setParameter("baseColor", Colors.RgbType.SRGB, 0.55f, 0.60f, 0.66f)
        }
    }

    /**
     * Shows a mesh from the C++ core: 7 floats per vertex (position in mm,
     * orientation quaternion), triangle indices, and min/max bounds.
     */
    fun setMesh(vertices: FloatArray, indices: IntArray, meshBounds: FloatArray) {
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
        orbit.fit(meshBounds, aspect())
    }

    fun fitView() {
        bounds?.let { orbit.fit(it, aspect()) }
    }

    fun destroy() {
        choreographer.removeFrameCallback(frameCallback)
        uiHelper.detach()
        clearMesh()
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
        camera.setProjection(orbit.fovDeg, aspect(), 0.5, 20_000.0, Camera.Fov.VERTICAL)
        val e = orbit.eye()
        camera.lookAt(e[0], e[1], e[2], orbit.targetX, orbit.targetY, orbit.targetZ, 0.0, 0.0, 1.0)
        if (renderer.beginFrame(chain, frameTimeNanos)) {
            renderer.render(view)
            renderer.endFrame()
        }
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
