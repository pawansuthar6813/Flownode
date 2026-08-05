Write-Host "Removing old frontend directory..."
if (Test-Path "frontend") {
    Remove-Item -Recurse -Force "frontend"
}

Write-Host "Creating Vite React JS project..."
npm create vite@latest frontend -- --template react
cd frontend

Write-Host "Installing Vite dependencies..."
npm install

Write-Host "Installing Tailwind CSS and other required libraries..."
npm install -D tailwindcss@3 postcss autoprefixer
npx tailwindcss init -p

npm install lucide-react @xyflow/react @monaco-editor/react react-router-dom

Write-Host "Vite setup complete!"
