package com.reandroid.plugin;

/**
 * 设置页里那块预览的最小契约。
 *
 * <p>实现方分别是 {@code GLESPreviewView}（OpenGL ES 版）和 {@code VKSurfaceView}
 * （Vulkan 版），设置页通过这份接口控制生命周期和读取场景：
 *
 * <ul>
 *   <li>{@link #stopRenderer()}：页面离开后台时让渲染停下来
 *   <li>{@link #releaseRenderer()}：预览被替换或页面销毁时释放渲染器
 *   <li>{@link #getScene()}：设置变了要把新的 prefs 推给场景。这里刻意返回 {@code Object} ——
 *       调用方是按方法名反射调 {@code setPluginPrefs(SharedPreferences)} 的（GL 与 VK
 *       用的是同一个 Scene 类），不需要知道具体类型。
 * </ul>
 */
public interface WallpaperPreview {

    /** 停掉渲染线程（页面不可见时调用）。 */
    void stopRenderer();

    /** Resume a retained preview when its host returns to the foreground. */
    default void resumeRenderer() {}

    /** Permanently release a preview that the host is discarding. Called on the UI thread. */
    default void releaseRenderer() {
        stopRenderer();
    }

    /** 预览正在使用的场景对象；没有就返回 null。 */
    Object getScene();

    /**
     * 模拟桌面翻页，让「随屏滚动」这类效果在全屏预览里也能看到。
     *
     * @param page  当前页，从 0 开始
     * @param pages 总页数
     */
    default void setPreviewPage(int page, int pages) {
        setPreviewScroll(page, pages);
    }

    /**
     * 连续翻页位置：0 表示第一页，1.5 表示停在第一页和第二页之间。
     * 拖动过程中按手指位置连续下发，松手后再平滑收尾到整数页。
     */
    default void setPreviewScroll(float page, int pages) {}
}
