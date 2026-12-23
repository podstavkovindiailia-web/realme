const SERVICE_DIRS = new Set(['.git', '.gradle', '.idea', '.venv', '__pycache__', 'node_modules', 'target', 'build', 'dist'])

export const filePath = (file) => file.webkitRelativePath || file.name

/** Файл лежит в папке, которую создают сборка, Git или IDE. */
export const isServiceFile = (file) =>
  filePath(file)
    .split('/')
    .slice(1, -1)
    .some((dir) => SERVICE_DIRS.has(dir))
