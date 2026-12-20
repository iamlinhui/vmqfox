/** 控制台固定使用浅色主题，初始化时清理历史深色偏好。 */
function bootstrapTheme(): void {
  document.documentElement.classList.remove('dark')
  try {
    localStorage.removeItem('vmq_theme')
  } catch {
    // 存储不可用不影响浅色主题。
  }
}

bootstrapTheme()
