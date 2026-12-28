package vn.sanve.be

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Rect
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import vn.sanve.be.core.BeDevice
import vn.sanve.be.core.BeScreen
import vn.sanve.be.core.Clickable
import vn.sanve.be.core.ScanException
import vn.sanve.be.core.UiNode

/** Must be used off the main thread. Every call throws InterruptedException once [isActive] is false. */
class AccessibilityBeDevice(
    private val service: AccessibilityService,
    private val isActive: () -> Boolean,
) : BeDevice {

    override fun openBe() {
        checkUsable()
        val intent = service.packageManager.getLaunchIntentForPackage(BE_PACKAGE)
            ?: throw ScanException("Chưa cài app Be")
        service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun snapshot(): List<UiNode>? {
        checkUsable()
        return beRoot()?.let { root -> visibleNodes(root).map { it.toUiNode() } }
    }

    override fun click(target: Clickable): Boolean {
        checkUsable()
        val nodes = visibleNodes(beRoot() ?: return false)
        val uiNodes = nodes.map { it.toUiNode() }
        val index = target.indexIn(BeScreen(uiNodes)) ?: return false
        val node = nodes[index]
        if (!node.refresh() || node.label() != uiNodes[index].label) return false
        val clickable = generateSequence(node) { it.parent }.firstOrNull { it.isClickable } ?: return false
        return clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    override fun back() {
        checkUsable()
        if (beRoot() != null) service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
    }

    override fun sleep(ms: Long) {
        checkActive()
        Thread.sleep(ms)
    }

    override fun now(): Long = SystemClock.elapsedRealtime()

    // The accessibility framework swallows thread interrupts while it waits for Be, so a flag is needed too.
    private fun checkActive() {
        if (!isActive()) throw InterruptedException()
    }

    private fun checkUsable() {
        checkActive()
        if (service.isPhoneLocked()) throw ScanException("Điện thoại đang khóa")
    }

    /**
     * Looks for Be's window rather than the active one, because any overlay can become active.
     * Windows that are fully covered are not listed, so this is null when another app is in front.
     */
    private fun beRoot(): AccessibilityNodeInfo? {
        service.clearCache()
        return service.windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .firstNotNullOfOrNull { window -> window.root?.takeIf { it.packageName?.toString() == BE_PACKAGE } }
    }

    private fun visibleNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> = buildList {
        fun visit(node: AccessibilityNodeInfo) {
            if (!node.isVisibleToUser) return
            add(node)
            for (i in 0 until node.childCount) node.getChild(i)?.let(::visit)
        }
        visit(root)
    }

    private fun AccessibilityNodeInfo.label(): String =
        text?.toString().orEmpty().ifEmpty { contentDescription?.toString().orEmpty() }

    private fun AccessibilityNodeInfo.toUiNode(): UiNode {
        val bounds = Rect().also(::getBoundsInScreen)
        return UiNode(label(), isScrollable, bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    private companion object {
        const val BE_PACKAGE = "xyz.be.customer"
    }
}

fun AccessibilityService.isPhoneLocked(): Boolean =
    getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
        !getSystemService(PowerManager::class.java).isInteractive
